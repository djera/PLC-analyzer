param(
    [string]$ConfigPath = (Join-Path $env:APPDATA 'iba-electron/application.properties'),
    [string]$UserSid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value,
    [switch]$Elevated
)
$ErrorActionPreference = 'Stop'
$serviceName = 'plc-analyzer-postgresql'
$stateDirectory = Join-Path $env:ProgramData 'PLC analyzer/PostgreSQL'
$statePath = Join-Path $stateDirectory 'setup.json'
$installer = Join-Path $PSScriptRoot 'postgresql-18.6-1-windows-x64.exe'

function Protect-File([string]$Path, [string]$OwnerSid) {
    $acl = New-Object Security.AccessControl.FileSecurity
    $acl.SetAccessRuleProtection($true, $false)
    foreach ($sid in @($OwnerSid, 'S-1-5-32-544', 'S-1-5-18') | Select-Object -Unique) {
        $identity = New-Object Security.Principal.SecurityIdentifier($sid)
        $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule($identity, 'FullControl', 'Allow')))
    }
    Set-Acl -LiteralPath $Path -AclObject $acl
}
function New-Password {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return [Convert]::ToBase64String($bytes)
}
function Has-OtherPostgres {
    if (Get-Service -ErrorAction SilentlyContinue | Where-Object { $_.Name -ne $serviceName -and ($_.Name -match 'postgres' -or $_.DisplayName -match 'PostgreSQL') }) { return $true }
    foreach ($view in @([Microsoft.Win32.RegistryView]::Registry64, [Microsoft.Win32.RegistryView]::Registry32)) {
        $hive = [Microsoft.Win32.RegistryKey]::OpenBaseKey([Microsoft.Win32.RegistryHive]::LocalMachine, $view)
        try {
            $key = $hive.OpenSubKey('SOFTWARE\PostgreSQL\Installations')
            if ($key) { try { if ($key.SubKeyCount -gt 0) { return $true } } finally { $key.Dispose() } }
        } finally { $hive.Dispose() }
    }
    return $false
}

try {
    $ownService = Get-Service -Name $serviceName -ErrorAction SilentlyContinue
    if (!$ownService -and (Has-OtherPostgres)) { exit 10 }
    $config = if (Test-Path -LiteralPath $ConfigPath) { [IO.File]::ReadAllText($ConfigPath) } else { '' }
    if ($config -match '(?m)^[ \t]*db-server[ \t]*[=:][ \t]*\S+' -and $config -match '(?m)^[ \t]*db-password[ \t]*[=:][ \t]*\S+') { exit 10 }
    $principal = New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())
    if (!$principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
        if ($Elevated) { throw 'Administrator privileges are required for PostgreSQL setup.' }
        $arguments = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -ConfigPath "{1}" -UserSid "{2}" -Elevated' -f $PSCommandPath, $ConfigPath, $UserSid
        $child = Start-Process -FilePath 'powershell.exe' -ArgumentList $arguments -Verb RunAs -WindowStyle Hidden -Wait -PassThru
        exit $child.ExitCode
    }
    if ($ownService -and !(Test-Path -LiteralPath $statePath)) { throw 'Existing app PostgreSQL service has no setup state; configure its credentials manually.' }
    New-Item -ItemType Directory -Path $stateDirectory -Force | Out-Null
    if (Test-Path -LiteralPath $statePath) {
        $state = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
    } else {
        $usedPorts = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port
        $port = 5432
        while ($usedPorts -contains $port) { $port++ }
        $programFiles = if ($env:ProgramW6432) { $env:ProgramW6432 } else { $env:ProgramFiles }
        $state = [pscustomobject]@{ port=$port; prefix=(Join-Path $programFiles 'PLC analyzer PostgreSQL/18'); adminPassword=(New-Password); appPassword=(New-Password) }
        [IO.File]::WriteAllText($statePath, '')
        Protect-File $statePath 'S-1-5-32-544'
        [IO.File]::WriteAllText($statePath, ($state | ConvertTo-Json))
    }
    if (!$ownService) {
        $signature = Get-AuthenticodeSignature -LiteralPath $installer
        if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Subject -notmatch 'EnterpriseDB') { throw 'PostgreSQL installer signature verification failed.' }
        $optionsPath = Join-Path $stateDirectory 'installer-options.txt'
        [IO.File]::WriteAllText($optionsPath, '')
        Protect-File $optionsPath 'S-1-5-32-544'
        try {
            $options = @('mode=unattended', 'unattendedmodeui=none', 'disable-components=pgAdmin,stackbuilder', 'enable_acledit=1', 'create_shortcuts=0', 'debuglevel=0', ('prefix='+$state.prefix), ('datadir='+(Join-Path $stateDirectory 'data')), ('serverport='+$state.port), ('servicename='+$serviceName), 'superaccount=postgres', ('superpassword='+$state.adminPassword))
            [IO.File]::WriteAllLines($optionsPath, $options)
            $process = Start-Process -FilePath $installer -ArgumentList ('--optionfile "'+$optionsPath+'"') -WindowStyle Hidden -Wait -PassThru
            if ($process.ExitCode -ne 0) { throw ('PostgreSQL installer exited with code '+$process.ExitCode) }
        } finally { Remove-Item -LiteralPath $optionsPath -Force -ErrorAction SilentlyContinue }
    }
    Start-Service -Name $serviceName
    $psql = Join-Path $state.prefix 'bin/psql.exe'
    $previousPassword = $env:PGPASSWORD
    $env:PGPASSWORD = $state.adminPassword
    try {
        $ready = $false
        for ($attempt=0; $attempt -lt 30; $attempt++) {
            & (Join-Path $state.prefix 'bin/pg_isready.exe') -h 127.0.0.1 -p $state.port -U postgres *> $null
            if ($LASTEXITCODE -eq 0) { $ready=$true; break }
            Start-Sleep -Seconds 1
        }
        if (!$ready) { throw 'PostgreSQL did not become ready.' }
        $sql = "SELECT format('CREATE ROLE plcanalyzer LOGIN PASSWORD %L', '$($state.appPassword)') WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='plcanalyzer');`n\gexec`nSELECT 'CREATE DATABASE liba OWNER plcanalyzer' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname='liba');`n\gexec`nALTER SYSTEM SET listen_addresses = 'localhost';"
        $sql | & $psql -X -w -h 127.0.0.1 -p $state.port -U postgres -d postgres -v ON_ERROR_STOP=1 *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Could not initialize the app database.' }
    } finally { $env:PGPASSWORD = $previousPassword }
    Restart-Service -Name $serviceName
    if (!$config) { $config = [IO.File]::ReadAllText((Join-Path $PSScriptRoot '../core/application.properties')) }
    $settings = @{ 'db-server'=('127.0.0.1:'+$state.port); 'db-user'='plcanalyzer'; 'db-password'=$state.appPassword; 'db-database'='liba' }
    foreach ($name in $settings.Keys) {
        $pattern = '(?m)^\s*'+[regex]::Escape($name)+'\s*[=:].*$'
        $line = $name+'='+$settings[$name]
        if ([regex]::IsMatch($config, $pattern)) { $config = [regex]::Replace($config, $pattern, $line) } else { $config += "`r`n"+$line }
    }
    New-Item -ItemType Directory -Path (Split-Path $ConfigPath -Parent) -Force | Out-Null
    if (!(Test-Path -LiteralPath $ConfigPath)) { [IO.File]::WriteAllText($ConfigPath, '') }
    Protect-File $ConfigPath $UserSid
    [IO.File]::WriteAllText($ConfigPath, $config)
    exit 0
} catch {
    Write-Error $_ -ErrorAction Continue
    exit 1
}
$ErrorActionPreference = 'Stop'
$destination = Join-Path (Split-Path $PSScriptRoot -Parent) 'resources/postgresql'
New-Item -ItemType Directory -Path $destination -Force | Out-Null
$installer = Join-Path $destination 'postgresql-18.6-1-windows-x64.exe'
$expectedHash = 'CAE561E98D09F3F4A1A95759249240F86F66D71DCF33D14B6F7BE894078401D1'
if (!(Test-Path -LiteralPath $installer)) {
    Invoke-WebRequest 'https://get.enterprisedb.com/postgresql/postgresql-18.6-1-windows-x64.exe' -OutFile $installer -UseBasicParsing
}
if ((Get-FileHash -LiteralPath $installer -Algorithm SHA256).Hash -ne $expectedHash) { throw 'PostgreSQL installer checksum mismatch' }
$signature = Get-AuthenticodeSignature -LiteralPath $installer
if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Subject -notmatch 'EnterpriseDB') { throw 'PostgreSQL installer signature verification failed' }
Write-Host 'PostgreSQL installer verified and ready for packaging.'
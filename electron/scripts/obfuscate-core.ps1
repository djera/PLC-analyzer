param(
    [Parameter(Mandatory=$true)][string]$InputJar,
    [Parameter(Mandatory=$true)][string]$OutputJar,
    [string]$JavaHome = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$inputPath = (Resolve-Path -LiteralPath $InputJar).Path
$outputPath = [IO.Path]::GetFullPath($OutputJar)
$java = Join-Path $JavaHome 'bin/java.exe'
$jmods = Join-Path $JavaHome 'jmods'
if (!(Test-Path -LiteralPath $java) -or !(Test-Path -LiteralPath $jmods)) { throw 'Obfuscation requires a full JDK 21+ (JAVA_HOME).' }
$work = Join-Path $root ('tools/obfuscation-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [guid]::NewGuid().ToString('N').Substring(0,8))
New-Item -ItemType Directory -Path $work -Force | Out-Null
$toolVersion = '7.10.0'
$toolZip = Join-Path $root "tools/proguard-$toolVersion.zip"
$expectedHash = '5aa88c434766a057a2ead3412acc01022bb444f9f1bfbae690a1d48b2006b242'
if (!(Test-Path -LiteralPath $toolZip)) {
    Invoke-WebRequest "https://github.com/Guardsquare/proguard/releases/download/v$toolVersion/proguard-$toolVersion.zip" -OutFile $toolZip -UseBasicParsing
}
if ((Get-FileHash -LiteralPath $toolZip -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expectedHash) { throw 'ProGuard checksum mismatch; refusing to run the build tool.' }
$toolDirectory = Join-Path $work 'tool'
Expand-Archive -LiteralPath $toolZip -DestinationPath $toolDirectory
$proguard = Join-Path $toolDirectory "proguard-$toolVersion/lib/proguard.jar"
if (!(Test-Path -LiteralPath $proguard)) { throw 'ProGuard distribution is missing lib/proguard.jar.' }

Add-Type -AssemblyName System.IO.Compression.FileSystem
$applicationJar = Join-Path $work 'application.jar'
$processedJar = Join-Path $work 'application-obfuscated.jar'
$mapping = Join-Path $work 'mapping.txt'
$configuration = Join-Path $work 'proguard.pro'
$stagedJar = Join-Path $work 'iba-core.jar'

function Copy-ZipEntry($Entry, $Archive) {
    $copy = $Archive.CreateEntry($Entry.FullName, [IO.Compression.CompressionLevel]::Optimal)
    $copy.LastWriteTime = $Entry.LastWriteTime
    $sourceStream = $Entry.Open()
    $targetStream = $copy.Open()
    try { $sourceStream.CopyTo($targetStream) } finally { $sourceStream.Dispose(); $targetStream.Dispose() }
}
function Quote-ProGuardPath([string]$Path) {
    if ($Path.Contains("'")) { throw 'ProGuard build paths must not contain single quotes.' }
    return "'" + $Path.Replace('\', '/') + "'"
}

# Only our classes are ProGuard input; dependency bytecode/resources are copied unchanged.
$source = [IO.Compression.ZipFile]::OpenRead($inputPath)
try {
    if ($source.GetEntry('META-INF/plc-analyzer-obfuscated')) { throw 'Input JAR is already obfuscated. Rebuild from Java source before obfuscating again.' }
    $application = [IO.Compression.ZipFile]::Open($applicationJar, [IO.Compression.ZipArchiveMode]::Create)
    try {
        $count = 0
        foreach ($entry in $source.Entries) {
            if ($entry.FullName -like 'djera/*.class') { Copy-ZipEntry $entry $application; $count++ }
        }
        if ($count -eq 0) { throw 'Input JAR contains no djera application classes.' }
    } finally { $application.Dispose() }
} finally { $source.Dispose() }

$lines = @(
    '-include ' + (Quote-ProGuardPath (Join-Path $root 'build/proguard-core.pro'))
    '-injars ' + (Quote-ProGuardPath $applicationJar)
    '-outjars ' + (Quote-ProGuardPath $processedJar)
    '-libraryjars ' + (Quote-ProGuardPath $inputPath) + '(!djera/**,!META-INF/versions/**,!module-info.class)'
    '-printmapping ' + (Quote-ProGuardPath $mapping)
)
foreach ($module in Get-ChildItem -LiteralPath $jmods -Filter '*.jmod' | Sort-Object Name) {
    $lines += '-libraryjars ' + (Quote-ProGuardPath $module.FullName) + '(!**.jar;!module-info.class)'
}
[IO.File]::WriteAllLines($configuration, $lines)
$stdoutLog = Join-Path $work 'proguard-output.log'
$stderrLog = Join-Path $work 'proguard-diagnostics.log'
$process = Start-Process -FilePath $java -ArgumentList @('-jar', ('"' + $proguard + '"'), ('"@' + $configuration + '"')) -WindowStyle Hidden -Wait -PassThru -RedirectStandardOutput $stdoutLog -RedirectStandardError $stderrLog
if ($process.ExitCode -ne 0) {
    Get-Content -LiteralPath $stderrLog -Tail 30
    throw "ProGuard failed. The existing bundled JAR has not been replaced. See $work"
}
Write-Host "ProGuard diagnostics: $stderrLog"

# Rebuild the archive to preserve dependency/resource bytes without in-place ZIP offset rewrites.
$bundle = [IO.Compression.ZipFile]::Open($stagedJar, [IO.Compression.ZipArchiveMode]::Create)
$entryNames = New-Object 'System.Collections.Generic.HashSet[string]' ([StringComparer]::Ordinal)
try {
    $original = [IO.Compression.ZipFile]::OpenRead($inputPath)
    try {
        foreach ($entry in $original.Entries) {
            if ($entry.FullName -notlike 'djera/*.class') {
                Copy-ZipEntry $entry $bundle
                $null = $entryNames.Add($entry.FullName)
            }
        }
    } finally { $original.Dispose() }
    $processed = [IO.Compression.ZipFile]::OpenRead($processedJar)
    try {
        foreach ($entry in $processed.Entries) {
            if (!$entry.FullName.EndsWith('.class')) { continue }
            if (!$entry.FullName.StartsWith('djera/')) { throw ('Unexpected application package: ' + $entry.FullName) }
            if (!$entryNames.Add($entry.FullName)) { throw ('Obfuscated class collides with a dependency: ' + $entry.FullName) }
            Copy-ZipEntry $entry $bundle
        }
    } finally { $processed.Dispose() }
    $marker = $bundle.CreateEntry('META-INF/plc-analyzer-obfuscated')
    $writer = New-Object IO.StreamWriter($marker.Open())
    try { $writer.WriteLine("ProGuard $toolVersion") } finally { $writer.Dispose() }
} finally { $bundle.Dispose() }

$hash = (Get-FileHash -LiteralPath $stagedJar -Algorithm SHA256).Hash.ToLowerInvariant()
[IO.File]::WriteAllText((Join-Path $work 'artifact-sha256.txt'), $hash)
New-Item -ItemType Directory -Path (Split-Path $outputPath -Parent) -Force | Out-Null
Copy-Item -LiteralPath $stagedJar -Destination $outputPath -Force
Write-Host "Obfuscated Java core: $outputPath"
Write-Host "Private mapping (keep with this release; do not distribute): $mapping"
Write-Host "Core SHA-256: $hash"
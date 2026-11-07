param(
    [string]$CorePath = (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent),
    [string]$Maven = 'mvn.cmd',
    [string]$MavenRepository = '',
    [string]$RuntimePath = ''
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
if (!$env:JAVA_HOME -or !(Test-Path (Join-Path $env:JAVA_HOME 'bin/jlink.exe'))) { throw 'Set JAVA_HOME to a full JDK 21 or newer.' }
$build = Join-Path $root ('tools/core-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
New-Item -ItemType Directory -Path $build -Force | Out-Null
foreach ($name in @('src', 'resources', 'pom.xml')) {
    Copy-Item -LiteralPath (Join-Path $CorePath $name) -Destination $build -Recurse
}
# Sanitize the configuration inside the JAR as well as the external template.
& node (Join-Path $PSScriptRoot 'generate-ladder.mjs') (Join-Path $build 'src/djera/analyzer/program/ladder.generated.js')
if ($LASTEXITCODE -ne 0) { throw 'Ladder renderer generation failed' }
$buildConfig = Join-Path $build 'resources/application.properties'
$buildConfigText = [regex]::Replace([IO.File]::ReadAllText($buildConfig), '(?m)^\s*db-(server|user|password|database)\s*[=:].*$', 'db-$1=')
[IO.File]::WriteAllText($buildConfig, $buildConfigText)

# Preserve binary resources and leave the original Maven project unchanged.
$pom = Join-Path $build 'pom.xml'
[IO.File]::WriteAllText($pom, [IO.File]::ReadAllText($pom).Replace('<filtering>true</filtering>', '<filtering>false</filtering>'))
$arguments = @('-B', '-ntp', '-f', $pom, '-DskipTests', 'package')
if ($MavenRepository) { $arguments += "-Dmaven.repo.local=$MavenRepository" }
& $Maven @arguments
if ($LASTEXITCODE -ne 0) { throw 'Core build failed' }
$destination = Join-Path $root 'resources/core'
New-Item -ItemType Directory -Path $destination -Force | Out-Null
$jar = Get-ChildItem (Join-Path $build 'target') -Filter '*-jar-with-dependencies.jar' | Select-Object -First 1
if (!$jar) { throw 'Core dependency jar missing' }
& (Join-Path $PSScriptRoot 'obfuscate-core.ps1') -InputJar $jar.FullName -OutputJar (Join-Path $destination 'iba-core.jar') -JavaHome $env:JAVA_HOME
Copy-Item (Join-Path $CorePath 'resources/application.properties') $destination -Force
# Installation provisions local credentials; never distribute the developer's DB settings.
$templatePath = Join-Path $destination 'application.properties'
$template = [IO.File]::ReadAllText($templatePath)
$template = [regex]::Replace($template, '(?m)^\s*db-(server|user|password|database)\s*[=:].*$', 'db-$1=')
[IO.File]::WriteAllText($templatePath, $template)

# PublicKeyLoader reads resources/keys relative to the application directory.
# Entries inside the fat JAR do not satisfy that filesystem lookup.
$keyDestination = Join-Path $root 'resources/keys'
New-Item -ItemType Directory -Path $keyDestination -Force | Out-Null
Get-ChildItem -LiteralPath (Join-Path $CorePath 'resources/keys') | Copy-Item -Destination $keyDestination -Recurse -Force
if (!$RuntimePath) {
    $RuntimePath = Join-Path $build 'runtime'
    & (Join-Path $env:JAVA_HOME 'bin/jlink.exe') --add-modules java.se,jdk.unsupported,jdk.crypto.ec,jdk.zipfs --strip-debug --no-header-files --no-man-pages --output $RuntimePath
    if ($LASTEXITCODE -ne 0) { throw 'Runtime build failed' }
}
$runtimeDestination = Join-Path $root 'resources/runtime'
New-Item -ItemType Directory -Path $runtimeDestination -Force | Out-Null
Get-ChildItem -LiteralPath $RuntimePath | Copy-Item -Destination $runtimeDestination -Recurse -Force
Write-Host "Core and Java runtime ready in $(Join-Path $root 'resources')"

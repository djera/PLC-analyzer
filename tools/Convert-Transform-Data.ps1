$ErrorActionPreference = 'Stop'
$directory = 'src\iba\transform'

function Get-InitializerValues([string]$path, [string]$property) {
    $text = Get-Content -LiteralPath $path -Raw
    $pattern = '(?s)\b' + [regex]::Escape($property) + '\s*\{\s*get;\s*\}\s*=\s*new\s+\w+(?:\[\d*\])?\s*\{(.*?)\};'
    $match = [regex]::Match($text, $pattern)
    if (-not $match.Success) { throw "Cannot find $property in $path" }
    return [regex]::Matches($match.Groups[1].Value, '0x[0-9A-Fa-f]+|(?<![A-Za-z0-9_])-?\d+') | ForEach-Object {
        if ($_.Value.StartsWith('0x')) { [Convert]::ToInt64($_.Value.Substring(2), 16) } else { [Int64]$_.Value }
    }
}

function Write-IntData([string]$className, [hashtable]$properties) {
    $builder = [Text.StringBuilder]::new()
    [void]$builder.AppendLine('package iba.transform;')
    [void]$builder.AppendLine()
    [void]$builder.AppendLine("public final class $className {")
    [void]$builder.AppendLine("    private $className() {}")
    foreach ($name in $properties.Keys) {
        [void]$builder.AppendLine()
        [void]$builder.AppendLine("    public static final int[] $name = {")
        $values = $properties[$name]
        for ($i = 0; $i -lt $values.Count; $i += 8) {
            $end = [Math]::Min($i + 7, $values.Count - 1)
            $items = for ($j = $i; $j -le $end; $j++) { '0x{0:x8}' -f ([uint32]$values[$j]) }
            $suffix = if ($end -lt $values.Count - 1) { ',' } else { '' }
            [void]$builder.AppendLine('        ' + ($items -join ', ') + $suffix)
        }
        [void]$builder.AppendLine('    };')
    }
    [void]$builder.AppendLine('}')
    Set-Content -LiteralPath (Join-Path $directory "$className.java") -Value $builder.ToString() -Encoding UTF8
}

function Write-ByteData([string]$className, [string]$name, [long[]]$values) {
    $bytes = [byte[]]($values | ForEach-Object { [byte]$_ })
    $base64 = [Convert]::ToBase64String($bytes)
    $chunks = @(for ($i = 0; $i -lt $base64.Length; $i += 8000) {
        $base64.Substring($i, [Math]::Min(8000, $base64.Length - $i))
    })
    $builder = [Text.StringBuilder]::new()
    [void]$builder.AppendLine('package iba.transform;')
    [void]$builder.AppendLine()
    [void]$builder.AppendLine('import java.util.Base64;')
    [void]$builder.AppendLine()
    [void]$builder.AppendLine("public final class $className {")
    [void]$builder.AppendLine("    private $className() {}")
    [void]$builder.AppendLine()
    [void]$builder.AppendLine("    public static final byte[] $name = Base64.getDecoder().decode(")
    for ($i = 0; $i -lt $chunks.Count; $i++) {
        $suffix = if ($i -lt $chunks.Count - 1) { ' +' } else { ');' }
        [void]$builder.AppendLine('            "' + $chunks[$i] + '"' + $suffix)
    }
    [void]$builder.AppendLine('}')
    Set-Content -LiteralPath (Join-Path $directory "$className.java") -Value $builder.ToString() -Encoding UTF8
}

Write-IntData 'Transform1Data' @{ DATA = @(Get-InitializerValues "$directory\Transform1Data.cs" 'Data') }
Write-IntData 'SharedData' @{ DATA = @(Get-InitializerValues "$directory\SharedData.cs" 'Data') }
$t7Data = @(Get-InitializerValues "$directory\Transform7Data.cs" 'Data')
$t7Indexes = @(Get-InitializerValues "$directory\Transform7Data.cs" 'Indexes')
$t7Counts = @(Get-InitializerValues "$directory\Transform7Data.cs" 'Counts')
Write-ByteData 'Transform7Bytes' 'DATA' $t7Data
Write-IntData 'Transform7IndexData' @{ INDEXES = $t7Indexes; COUNTS = $t7Counts }
Write-ByteData 'Transform12Data' 'BIG_INT_DATA' @(Get-InitializerValues "$directory\Transform12Data.cs" 'BigIntData')

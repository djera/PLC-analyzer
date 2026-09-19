$ErrorActionPreference = 'Stop'
$sourceDirectory = 'src\iba\fingerprint'

function Values([string]$text) {
    return @([regex]::Matches($text, '0x[0-9A-Fa-f]+|(?<![A-Za-z0-9_])-?\d+') | ForEach-Object {
        if ($_.Value.StartsWith('0x')) { [Convert]::ToUInt32($_.Value.Substring(2), 16) } else { [int64]$_.Value }
    })
}

function PropertyBody([string]$text, [string]$name, [string]$nextName) {
    $start = $text.IndexOf($name)
    if ($start -lt 0) { throw "Missing $name" }
    $end = if ($nextName) { $text.IndexOf($nextName, $start + $name.Length) } else { $text.LastIndexOf('};') }
    return $text.Substring($start, $end - $start)
}

function UShortCollections([string]$body) {
    return @([regex]::Matches($body, '(?s)new ushort\[\]\s*\{(.*?)\}') | ForEach-Object {
        ,@(Values $_.Groups[1].Value)
    })
}

function Encode-UShorts([object[]]$values) {
    $bytes = [byte[]]::new($values.Count * 2)
    for ($i = 0; $i -lt $values.Count; $i++) {
        $value = [uint16]$values[$i]
        $bytes[$i * 2] = [byte]($value -band 0xff)
        $bytes[$i * 2 + 1] = [byte](($value -shr 8) -band 0xff)
    }
    return [Convert]::ToBase64String($bytes)
}

$constantsText = Get-Content "$sourceDirectory\FingerprintConsts.cs" -Raw
Write-Host 'loaded constants'
$bigBody = [regex]::Match($constantsText, '(?s)BigContextInitialValue.*?\{(.*?)\};').Groups[1].Value
$xorBody = [regex]::Match($constantsText, '(?s)XorMagic.*?\{(.*?)\};').Groups[1].Value
$data1 = UShortCollections (PropertyBody $constantsText 'Data1Collection' 'Data2Collection')
$data2 = UShortCollections (PropertyBody $constantsText 'Data2Collection' '')
Write-Host "parsed collections: $($data1.Count), $($data2.Count)"

$b = [Text.StringBuilder]::new()
[void]$b.AppendLine('package iba.fingerprint;')
[void]$b.AppendLine()
[void]$b.AppendLine('import java.util.Base64;')
[void]$b.AppendLine()
[void]$b.AppendLine('public final class FingerprintConsts {')
[void]$b.AppendLine('    public static final int FINGERPRINT_LENGTH = 8;')
[void]$b.AppendLine('    static final int NUMBER_OF_MUTATIONS = 20;')
[void]$b.AppendLine('    static final int SMALL_CONTEXT_LENGTH = 272;')
[void]$b.AppendLine('    static final int BIG_CONTEXT_LENGTH_DWORD = 47;')
[void]$b.AppendLine('    private FingerprintConsts() {}')
foreach ($pair in @(@('BIG_CONTEXT_INITIAL_VALUE', (Values $bigBody)), @('XOR_MAGIC', (Values $xorBody)))) {
    [void]$b.AppendLine("    public static final int[] $($pair[0]) = {")
    $values = @($pair[1])
    for ($i = 0; $i -lt $values.Count; $i += 8) {
        $end = [Math]::Min($i + 7, $values.Count - 1)
        $items = for ($j = $i; $j -le $end; $j++) { '0x{0:x8}' -f ([uint32]$values[$j]) }
        [void]$b.AppendLine('        ' + ($items -join ', ') + $(if ($end -lt $values.Count - 1) {','} else {''}))
    }
    [void]$b.AppendLine('    };')
}
foreach ($pair in @(@('DATA1_COLLECTION', $data1), @('DATA2_COLLECTION', $data2))) {
    [void]$b.AppendLine("    public static final short[][] $($pair[0]) = {")
    $collections = @($pair[1])
    for ($i = 0; $i -lt $collections.Count; $i++) {
        $encoded = Encode-UShorts @($collections[$i])
        [void]$b.AppendLine('        decodeShorts("' + $encoded + '")' + $(if ($i -lt $collections.Count - 1) {','} else {''}))
    }
    [void]$b.AppendLine('    };')
}
[void]$b.AppendLine('    private static short[] decodeShorts(String encoded) {')
[void]$b.AppendLine('        byte[] bytes = Base64.getDecoder().decode(encoded);')
[void]$b.AppendLine('        short[] result = new short[bytes.length / 2];')
[void]$b.AppendLine('        for (int i = 0; i < result.length; i++)')
[void]$b.AppendLine('            result[i] = (short) ((bytes[i * 2] & 0xff) | ((bytes[i * 2 + 1] & 0xff) << 8));')
[void]$b.AppendLine('        return result;')
[void]$b.AppendLine('    }')
[void]$b.AppendLine('}')
Set-Content "$sourceDirectory\FingerprintConsts.java" $b.ToString() -Encoding UTF8
Write-Host 'wrote constants'

$mutatorText = Get-Content "$sourceDirectory\ContextMutator.cs" -Raw
$methods = [regex]::Matches($mutatorText, '(?s)private static void Mutate(\d+)\(Span<uint> dataArray\)\s*\{(.*?)\n    \}')
$b = [Text.StringBuilder]::new()
[void]$b.AppendLine('package iba.fingerprint;')
[void]$b.AppendLine()
[void]$b.AppendLine('public final class ContextMutator {')
[void]$b.AppendLine('    private ContextMutator() {}')
[void]$b.AppendLine('    public static void mutate(int[] bigContext, int mutationIndex) {')
[void]$b.AppendLine('        switch (mutationIndex) {')
for ($i = 0; $i -lt 20; $i++) { [void]$b.AppendLine("            case ${i}: mutate$($i + 1)(bigContext); return;") }
[void]$b.AppendLine('            default: throw new IllegalArgumentException("mutationIndex must be between 0 and 19");')
[void]$b.AppendLine('        }')
[void]$b.AppendLine('    }')
foreach ($method in $methods) {
    [void]$b.AppendLine("    private static void mutate$($method.Groups[1].Value)(int[] dataArray) {")
    $body = $method.Groups[2].Value -replace '0x([0-9A-Fa-f]+)U\b', '0x$1'
    foreach ($line in ($body -split "`r?`n")) { [void]$b.AppendLine('    ' + $line.TrimEnd()) }
    [void]$b.AppendLine('    }')
}
[void]$b.AppendLine('}')
Set-Content "$sourceDirectory\ContextMutator.java" $b.ToString() -Encoding UTF8
Write-Host 'wrote mutator'

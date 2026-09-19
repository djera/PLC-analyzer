$ErrorActionPreference = 'Stop'

$sourceDirectory = Join-Path $PSScriptRoot '..\src\nine'
$destinationDirectory = Join-Path $PSScriptRoot '..\src\iba\nine'
New-Item -ItemType Directory -Force -Path $destinationDirectory | Out-Null

foreach ($partNumber in 1..11) {
    $sourcePath = Join-Path $sourceDirectory ("Part{0}.cs" -f $partNumber)
    $destinationPath = Join-Path $destinationDirectory ("Part{0}.java" -f $partNumber)
    $text = Get-Content -LiteralPath $sourcePath -Raw

    $text = $text -replace '(?m)^using .*?\r?\n', ''
    $text = $text -replace '(?m)^namespace .*?;\r?\n', "package iba.nine;`r`n"
    $text = $text -replace "`r?`n", "`r`n"
    $text = $text -replace 'internal static class (Part\d+)', 'public final class $1'
    $text = $text -replace 'public static void Execute\(ReadOnlySpan<byte> source, Span<uint> locals\)', 'public static void execute(byte[] source, int[] locals)'
    $text = $text -replace 'public static void Execute\(Span<byte> destination, Span<uint> locals\)', 'public static void execute(byte[] destination, int[] locals)'
    $text = $text -replace 'public static void Execute\(Span<uint> locals\)', 'public static void execute(int[] locals)'
    $text = $text -replace 'var src = MemoryMarshal\.Cast<byte, uint>\(source\);', 'int[] src = LittleEndian.toIntArray(source);'
    $text = $text -replace 'var dst = MemoryMarshal\.Cast<byte, uint>\(destination\);', 'int[] dst = new int[destination.length / Integer.BYTES];'

    # Every shifted value is a C# uint. Java int must therefore use logical shift.
    $text = $text -replace '>>', '>>>'

    if ($partNumber -eq 11) {
        $methodEnd = $text.LastIndexOf("    }`r`n}")
        if ($methodEnd -lt 0) {
            throw "Could not find Part11 method ending"
        }
        $text = $text.Insert($methodEnd, "        LittleEndian.writeInts(destination, dst);`r`n")
    }

    $methodPattern = '(?s)    public static void execute\((.*?)\)\r\n    \{\r\n(.*?)\r\n    \}\r\n\}'
    $methodMatch = [regex]::Match($text, $methodPattern)
    if (-not $methodMatch.Success) {
        throw "Could not locate generated method in Part$partNumber"
    }

    $parameters = $methodMatch.Groups[1].Value
    $body = $methodMatch.Groups[2].Value
    $chunkParameters = 'int[] locals'
    $chunkArguments = 'locals'
    $wrapperPrefix = ''
    $wrapperSuffix = ''

    if ($partNumber -le 2) {
        $body = $body -replace '^        int\[\] src = LittleEndian\.toIntArray\(source\);\r\n\r\n', ''
        $chunkParameters = 'int[] src, int[] locals'
        $chunkArguments = 'src, locals'
        $wrapperPrefix = "        int[] src = LittleEndian.toIntArray(source);`r`n"
    }
    elseif ($partNumber -eq 11) {
        $body = $body -replace '^        int\[\] dst = new int\[destination\.length / Integer\.BYTES\];\r\n\r\n', ''
        $body = $body -replace '\r\n        LittleEndian\.writeInts\(destination, dst\);$', ''
        $chunkParameters = 'int[] dst, int[] locals'
        $chunkArguments = 'dst, locals'
        $wrapperPrefix = "        int[] dst = new int[destination.length / Integer.BYTES];`r`n"
        $wrapperSuffix = "        LittleEndian.writeInts(destination, dst);`r`n"
    }

    $chunks = [System.Collections.Generic.List[string]]::new()
    $chunkLines = [System.Collections.Generic.List[string]]::new()
    $statementCount = 0
    foreach ($line in ($body -split "`r`n")) {
        $chunkLines.Add($line)
        if ($line.TrimEnd().EndsWith(';')) {
            $statementCount++
        }
        if ($statementCount -ge 150) {
            $chunks.Add(($chunkLines -join "`r`n"))
            $chunkLines.Clear()
            $statementCount = 0
        }
    }
    if ($chunkLines.Count -gt 0) {
        $chunks.Add(($chunkLines -join "`r`n"))
    }

    $replacement = "    public static void execute($parameters)`r`n    {`r`n$wrapperPrefix"
    for ($i = 0; $i -lt $chunks.Count; $i++) {
        $replacement += "        executeChunk$i($chunkArguments);`r`n"
    }
    $replacement += "$wrapperSuffix    }`r`n"

    for ($i = 0; $i -lt $chunks.Count; $i++) {
        $replacement += "`r`n    private static void executeChunk$i($chunkParameters)`r`n    {`r`n"
        $replacement += $chunks[$i]
        $replacement += "`r`n    }`r`n"
    }
    $replacement += '}'
    $text = $text.Substring(0, $methodMatch.Index) + $replacement

    Set-Content -LiteralPath $destinationPath -Value $text -Encoding UTF8
}

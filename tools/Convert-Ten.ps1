param(
    [string]$SourceDirectory = "src\iba\monolith\ten"
)

$ErrorActionPreference = "Stop"

function Get-Statements {
    param([string[]]$Lines)

    $statements = [System.Collections.Generic.List[string]]::new()
    $current = [System.Collections.Generic.List[string]]::new()
    foreach ($line in $Lines) {
        $trimmed = $line.Trim()
        if ($trimmed.Length -eq 0) { continue }
        $current.Add($trimmed)
        if ($trimmed.EndsWith(";")) {
            $statements.Add(($current -join " "))
            $current.Clear()
        }
    }
    if ($current.Count -ne 0) {
        throw "Unterminated statement: $($current -join ' ')"
    }
    return $statements
}

function Convert-Part {
    param(
        [int]$PartNumber,
        [int]$StatementsPerChunk = 120
    )

    $sourcePath = Join-Path $SourceDirectory "Part$PartNumber.cs"
    $destinationPath = Join-Path $SourceDirectory "Part$PartNumber.java"
    $text = Get-Content -LiteralPath $sourcePath -Raw

    $methodStart = $text.IndexOf("public static void Execute")
    if ($methodStart -lt 0) { throw "Execute method not found in $sourcePath" }
    $bodyStart = $text.IndexOf('{', $methodStart) + 1
    $bodyEnd = $text.LastIndexOf('}')
    $bodyEnd = $text.LastIndexOf('}', $bodyEnd - 1)
    $body = $text.Substring($bodyStart, $bodyEnd - $bodyStart)

    $lines = $body -split "`r?`n"
    $lines = $lines | Where-Object {
        $_ -notmatch 'MemoryMarshal\.Cast<byte, uint>'
    }
    $statements = @(Get-Statements $lines)
    $statements = $statements | ForEach-Object { $_ -replace '>>', '>>>' }

    $chunkCount = [Math]::Ceiling($statements.Count / $StatementsPerChunk)
    $builder = [System.Text.StringBuilder]::new()
    [void]$builder.AppendLine('package iba.monolith.ten;')
    [void]$builder.AppendLine()
    [void]$builder.AppendLine("public final class Part$PartNumber {")
    [void]$builder.AppendLine("    private Part$PartNumber() {}")
    [void]$builder.AppendLine()

    switch ($PartNumber) {
        1 {
            [void]$builder.AppendLine('    public static void execute(byte[] source, int[] locals) {')
            [void]$builder.AppendLine('        int[] src = LittleEndian.toIntArray(source);')
        }
        2 {
            [void]$builder.AppendLine('    public static void execute(int[] locals) {')
        }
        3 {
            [void]$builder.AppendLine('    public static void execute(byte[] destination, int[] locals) {')
            [void]$builder.AppendLine('        int[] dst = new int[destination.length / Integer.BYTES];')
        }
    }
    for ($chunk = 0; $chunk -lt $chunkCount; $chunk++) {
        [void]$builder.AppendLine("        chunk$chunk($(if ($PartNumber -eq 1) {'src, locals'} elseif ($PartNumber -eq 2) {'locals'} else {'dst, locals'}));")
    }
    if ($PartNumber -eq 3) {
        [void]$builder.AppendLine('        LittleEndian.writeIntArray(dst, destination);')
    }
    [void]$builder.AppendLine('    }')

    for ($chunk = 0; $chunk -lt $chunkCount; $chunk++) {
        $first = $chunk * $StatementsPerChunk
        $last = [Math]::Min($first + $StatementsPerChunk, $statements.Count) - 1
        [void]$builder.AppendLine()
        $parameters = if ($PartNumber -eq 1) {'int[] src, int[] locals'} elseif ($PartNumber -eq 2) {'int[] locals'} else {'int[] dst, int[] locals'}
        [void]$builder.AppendLine("    private static void chunk$chunk($parameters) {")
        for ($index = $first; $index -le $last; $index++) {
            [void]$builder.AppendLine("        $($statements[$index])")
        }
        [void]$builder.AppendLine('    }')
    }
    [void]$builder.AppendLine('}')

    Set-Content -LiteralPath $destinationPath -Value $builder.ToString() -Encoding UTF8
}

1..3 | ForEach-Object { Convert-Part $_ }

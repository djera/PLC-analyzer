$ErrorActionPreference = 'Stop'
$source = Get-Content 'src\iba\integrity\HarpoCrc32.cs' -Raw
$tableBody = [regex]::Match($source, '(?s)CrcTable\s*=.*?\{(.*?)\};').Groups[1].Value
$values = @([regex]::Matches($tableBody, '\d+') | ForEach-Object { [uint32]$_.Value })
if ($values.Count -ne 256) { throw "Expected 256 CRC entries, found $($values.Count)" }
$b = [Text.StringBuilder]::new()
[void]$b.AppendLine('package iba.integrity;')
[void]$b.AppendLine()
[void]$b.AppendLine('import java.nio.charset.StandardCharsets;')
[void]$b.AppendLine()
[void]$b.AppendLine('public final class HarpoCrc32 {')
[void]$b.AppendLine('    private static final int[] CRC_TABLE = {')
for ($i = 0; $i -lt $values.Count; $i += 8) {
    $end = [Math]::Min($i + 7, $values.Count - 1)
    $items = for ($j = $i; $j -le $end; $j++) { '0x{0:x8}' -f $values[$j] }
    [void]$b.AppendLine('        ' + ($items -join ', ') + $(if ($end -lt 255) {','} else {''}))
}
[void]$b.AppendLine('    };')
[void]$b.AppendLine('    private int result;')
[void]$b.AppendLine('    public int getResult() { return result; }')
[void]$b.AppendLine('    public long getUnsignedResult() { return result & 0xffffffffL; }')
[void]$b.AppendLine('    public void update(String value) {')
[void]$b.AppendLine('        if (value == null) throw new IllegalArgumentException("value cannot be null");')
[void]$b.AppendLine('        update(value.getBytes(StandardCharsets.UTF_8));')
[void]$b.AppendLine('    }')
[void]$b.AppendLine('    public void updateWith(int value) {')
[void]$b.AppendLine('        updateWith((byte) value); updateWith((byte) (value >>> 8));')
[void]$b.AppendLine('        updateWith((byte) (value >>> 16)); updateWith((byte) (value >>> 24));')
[void]$b.AppendLine('    }')
[void]$b.AppendLine('    public void update(byte[] bytes) {')
[void]$b.AppendLine('        if (bytes == null) throw new IllegalArgumentException("bytes cannot be null");')
[void]$b.AppendLine('        for (byte value : bytes) updateWith(value);')
[void]$b.AppendLine('    }')
[void]$b.AppendLine('    public void updateWith(byte value) {')
[void]$b.AppendLine('        result = CRC_TABLE[(value & 0xff) ^ (result >>> 24)] ^ result << 8;')
[void]$b.AppendLine('    }')
[void]$b.AppendLine('    public void reset() { result = 0; }')
[void]$b.AppendLine('}')
Set-Content 'src\iba\integrity\HarpoCrc32.java' $b.ToString() -Encoding UTF8

package djera.analyzer.program.elements;

import java.math.BigInteger;

final class PlcNumbers {
    private PlcNumbers() { }
    static boolean isInteger(String type) {
        return type.matches("SINT|USINT|INT|UINT|DINT|UDINT|LINT|ULINT");
    }
    static void checkRange(BigInteger value, String type) {
        int bits;
        switch (type) {
            case "SINT": case "USINT": bits = 8; break;
            case "INT": case "UINT": bits = 16; break;
            case "DINT": case "UDINT": bits = 32; break;
            case "LINT": case "ULINT": bits = 64; break;
            default: throw new UnsupportedOperationException("Unsupported integer type " + type);
        }
        boolean unsigned = type.startsWith("U");
        BigInteger limit = BigInteger.ONE.shiftLeft(unsigned ? bits : bits - 1);
        BigInteger min = unsigned ? BigInteger.ZERO : limit.negate();
        if (value.compareTo(min) < 0 || value.compareTo(limit) >= 0)
            throw new ArithmeticException("Result outside " + type + " range; no CPU-specific overflow result simulated");
    }
}

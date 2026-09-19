package djera.analyzer.transform;

import djera.analyzer.monolith.Monolith3;
import djera.analyzer.monolith.Monolith4;
import djera.analyzer.monolith.Monolith5;
import djera.analyzer.monolith.Monolith6;
import djera.analyzer.monolith.Monolith7;

final class TransformMonoliths {
    private TransformMonoliths() {}

    static void m3(byte[] d, int d1, int d2, byte[] a, int ao, byte[] b, int bo, byte[] c, int co) {
        byte[] x = new byte[72], y = new byte[72];
        Monolith3.withCopy(x, y, part(a, ao, 72), part(b, bo, 72), part(c, co, 24));
        TransformSupport.put(d, d1, x); TransformSupport.put(d, d2, y);
    }
    static void m4(byte[] d, int at, byte[] a, int ao, byte[] b, int bo) {
        byte[] x = new byte[72]; Monolith4.withCopy(x, part(a, ao, 72), part(b, bo, 72)); TransformSupport.put(d, at, x);
    }
    static void m5(byte[] destination1, int d1, byte[] destination2, int d2,
            byte[] a, int ao, byte[] b, int bo, byte[] c, int co) {
        byte[] x = new byte[24], y = new byte[24];
        Monolith5.withCopy(x, y, part(a, ao, 72), part(b, bo, 72), part(c, co, 72));
        TransformSupport.put(destination1, d1, x); TransformSupport.put(destination2, d2, y);
    }
    static void m6(byte[] d, int d1, int d2, byte[] a, int ao, byte[] b, int bo, byte[] c, int co) {
        byte[] x = new byte[72], y = new byte[72];
        Monolith6.withCopy(x, y, part(a, ao, 72), part(b, bo, 72), part(c, co, 72));
        TransformSupport.put(d, d1, x); TransformSupport.put(d, d2, y);
    }
    static void m7(byte[] d, int d1, int d2, byte[] a, int ao, byte[] b, int bo) {
        byte[] x = new byte[72], y = new byte[72];
        Monolith7.withCopy(x, y, part(a, ao, 24), part(b, bo, 72));
        TransformSupport.put(d, d1, x); TransformSupport.put(d, d2, y);
    }
    private static byte[] part(byte[] value, int offset, int length) { return TransformSupport.slice(value, offset, length); }
}

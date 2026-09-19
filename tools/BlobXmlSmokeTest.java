package ledinek.iba;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.zip.Deflater;

import com.fasterxml.jackson.databind.JsonNode;

import ledinek.iba.zlib.ZlibDictionaries;

public final class BlobXmlSmokeTest {
    public static void main(String[] args) throws Exception {
        Method decoder = S7CommPlusPacket.class
                .getDeclaredMethod("tryDecodeCompressedXml", byte[].class);
        decoder.setAccessible(true);

        byte[] xml = "<Root id=\"7\"><Item>A</Item><Item>B</Item></Root>"
                .getBytes(StandardCharsets.UTF_8);

        checkRoot(decoder.invoke(null, (Object) deflate(xml, null)));
        checkRoot(decoder.invoke(null, (Object) deflate(
                xml, ZlibDictionaries.get((int) 0x845fc605L))));

        S7CommPlusPacket.BlobValue plainBlob =
                new S7CommPlusPacket.BlobValue(1, new byte[] { 1, 2, 3 });
        if (plainBlob.containsJson()) {
            throw new AssertionError("Plain blob incorrectly reports JSON content");
        }

        if (decoder.invoke(null, (Object) xml) != null) {
            throw new AssertionError("Uncompressed bytes were treated as compressed XML");
        }

        System.out.println("Blob XML smoke test passed");
    }

    private static byte[] deflate(byte[] value, byte[] dictionary) {
        Deflater deflater = new Deflater();
        if (dictionary != null) deflater.setDictionary(dictionary);
        deflater.setInput(value);
        deflater.finish();

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[256];
        while (!deflater.finished()) {
            int count = deflater.deflate(buffer);
            output.write(buffer, 0, count);
        }
        deflater.end();
        return output.toByteArray();
    }

    private static void checkRoot(Object decoded) {
        if (!(decoded instanceof JsonNode) || !((JsonNode) decoded).has("Root")) {
            throw new AssertionError("Compressed XML was not converted to a JSON-compatible object");
        }
    }
}

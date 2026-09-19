package djera.analyzer;

import java.nio.charset.StandardCharsets;

public final class Cotp {
    public static final int CR = 0xE0;
    public static final int CC = 0xD0;
    public static final int DATA = 0xF0;
    public static final int TPDU_SIZE_PARAM = 0xC0;
    public static final int TPDU_SIZE_1024 = 0x0A;
    
    public static final int SRC_TSAP_PARAM = 0xC1;
    public static final int DST_TSAP_PARAM = 0xC2;
    
    public static final int TPDU_SIZE = 1024;
    public static byte[] COTP_HEADER = { 0x03, 0x00 };
    
    private Cotp() {}

    public static byte[] connectionRequest(int destinationReference, int sourceReference, int tpduSizeCode, byte[] sourceTsap, byte[] destinationTsap) {
        byte[] params = parameters(sourceReference, destinationReference, tpduSizeCode, sourceTsap, destinationTsap);        
        return new WireWriter().bytes(COTP_HEADER).u16(params.length+5).u8(params.length).bytes(params).toByteArray();
    }

    public static byte[] asciiTsap(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] parameters(int sourceReference, int destinationReference, int tpduSizeCode, byte[] sourceTsap, byte[] destinationTsap) {
        if (sourceTsap.length > 255 || destinationTsap.length > 255) {
            throw new IllegalArgumentException("TSAP too long");
        }
        
        return new WireWriter().u8(CR).u16(destinationReference).u16(sourceReference)
        	.u8(0).u8(TPDU_SIZE_PARAM).u8(1).u8(TPDU_SIZE_1024)
        	.u8(SRC_TSAP_PARAM).u8(sourceTsap.length).bytes(sourceTsap)
        	.u8(DST_TSAP_PARAM).u8(destinationTsap.length).bytes(destinationTsap).toByteArray();
    }

}

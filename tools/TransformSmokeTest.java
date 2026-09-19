package iba.transform;

import iba.AuthorizationData;
import iba.S7CommPlusPacket;
import iba.S7CryptoContext;
import java.util.Arrays;

public final class TransformSmokeTest {
    public static void main(String[] args) {
        check(Transform1Data.DATA.length == 192, "Transform1Data length");
        check(SharedData.DATA.length == 36, "SharedData length");
        check(Transform7Data.DATA.length == 256, "Transform7 data length");
        check(Transform7Data.INDEXES.length == 498, "Transform7 indexes length");
        check(Transform7Data.COUNTS.length == 498, "Transform7 counts length");
        check(Transform12Metadata.DATA.length >= 4, "Transform12 metadata length");

        byte[] lut = new byte[LutGenerator.DESTINATION_SIZE];
        LutGenerator.execute(lut, new byte[16]);
        ChecksumTransform.execute(new byte[16], new byte[16], lut);
        PreSeedTransform.execute(new byte[PreSeedTransform.DESTINATION_SIZE], new byte[24]);
        KeyDerivationTransform.execute(new byte[KeyDerivationTransform.DESTINATION_SIZE], new byte[60]);

        byte[] transform7Source = Arrays.copyOfRange(Transform7Data.DATA, 0xd8, 0x100);
        Transform7.execute(new byte[Transform7.DESTINATION_SIZE], new byte[20], new byte[20], transform7Source);

        S7CryptoContext crypto = new S7CryptoContext(new byte[24], new byte[24], LutGenerator.DESTINATION_SIZE);
        S7CommPlusPacket packet = new S7CommPlusPacket(
                S7CommPlusPacket.Opcode.REQUEST, S7CommPlusPacket.Function.CREATE_OBJECT,
                0, 0, 0, 0, null, 0, null, new byte[0]);
        AuthorizationData authorization = new AuthorizationData(packet);
        authorization.generatedKey = crypto;
        int written = authorization.encryptFullBlocks(new byte[48], new byte[20], 0);
        check(written == 48, "encrypted block length");
        check(authorization.getEncryptedBytes() == 32, "encrypted byte counter");
        int finalWritten = authorization.encryptFinalBlock(new byte[24], 0);
        check(finalWritten == 24, "encrypted final block length");
        check(authorization.getEncryptedBytes() == 40, "final encrypted byte counter");
        byte[] sessionKey = new byte[24];
        AuthorizationData.deriveSessionKey(sessionKey, new byte[24], new byte[18]);
        check(!Arrays.equals(sessionKey, new byte[24]), "derived session key");
        System.out.println("transform smoke test passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

package djera.analyzer;

import djera.analyzer.AuthorizationData.Family;

public final class SiemensCsiKeyFlags {

    public static final int KEY_TYPE_SYMMETRIC_SESSION_KEY = 0x01;
    public static final int KEY_TYPE_CPU_PUBLIC_KEY = 0x02;
    public static final int KEY_TYPE_FAMILY_PUBLIC_KEY = 0x04;
    public static final int KEY_TYPE_COMM_PUBLIC_KEY = 0x10;
    public static final int KEY_FAMILY_CPU_1500 = 0x0000;
    public static final int KEY_FAMILY_CPU_1200 = 0x0100;
    public static final int KEY_FAMILY_WIN_AC = 0x0200;
    public static final int KEY_FAMILY_VPLC = 0x0300;
    public static final int KEY_FAMILY_OPEN_SSL = 0x8000;
    public static final int KEY_FAMILY_PMS = 0x8200;
    public static final int KEY_FAMILY_NO_SECURITY = 0xFF00;

    private SiemensCsiKeyFlags() {
        // Utility class; prevent construction.
    }

    public static int getFamilyFlags(Family keyFamily) {
        if (keyFamily == null) {
            throw new IllegalArgumentException("Key family cannot be null");
        }

        switch (keyFamily) {
            case CPU1500:
                return KEY_FAMILY_CPU_1500;
            case CPU1200:
                return KEY_FAMILY_CPU_1200;
            case PLCSIM:
                return KEY_FAMILY_VPLC;
            default:
                throw new IllegalArgumentException("Invalid public key family: " + keyFamily);
        }
    }

    public static int getSymmetricKeyFlags(Family keyFamily) {
        return KEY_TYPE_SYMMETRIC_SESSION_KEY | getFamilyFlags(keyFamily);
    }

    public static int getCommPublicKeyFlags(Family keyFamily) {
        return KEY_TYPE_COMM_PUBLIC_KEY |  getFamilyFlags(keyFamily);
    }

    public static String getSiemensFamilyName(Family keyFamily) {
        if (keyFamily == null) {
            return "UnknownKeyFamily(null)";
        }

        switch (keyFamily) {
            case CPU1500:
                return "KeyFamilyCPU1500";
            case CPU1200:
                return "KeyFamilyCPU1200";
            case PLCSIM:
                return "KeyFamilyVPLC";
            default:
                return "UnknownKeyFamily("+keyFamily.ordinal()+")";
        }
    }
}
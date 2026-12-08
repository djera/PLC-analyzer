package djera.analyzer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import djera.analyzer.fingerprint.HarpoFingerprint;
import djera.analyzer.integrity.HarpoPacketDigest;
import djera.analyzer.models.S7CommPlusPacket;
import djera.analyzer.models.S7CommPlusPacket.Attribute;
import djera.analyzer.models.S7CommPlusPacket.Struct;
import djera.analyzer.models.S7CommPlusPacket.StringValue;
import djera.analyzer.models.S7CommPlusPacket.USintArr;
import djera.analyzer.transform.BigIntOperations;
import djera.analyzer.transform.ChecksumTransform;
import djera.analyzer.transform.KeyDerivationTransform;
import djera.analyzer.transform.LutGenerator;
import djera.analyzer.transform.PreSeedTransform;
import djera.analyzer.transform.SeedTransform;

public class AuthorizationData {
	public static final int SESSION_VERSION = 306;
	public static final int expectedArguments = 2;
	private static final int PUBLIC_KEY_LENGTH_REAL_PLC = 40;
	private static final int PUBLIC_KEY_LENGTH_PLC_SIM = 64;
	private static final int KEY_ID_LENGTH = 8;
	private static final int KEY_PART_LENGTH = 24;
	private static final int DESTINATION_SIZE = 0x1000;
	private static final byte[] DERIVE_KEY_ID_MAGIC = "DERIVE".getBytes(StandardCharsets.US_ASCII);
	
	public String publicKeyString = "";
	public String publicKeyFamily = "";
	public Family family;
	public byte[] actualPublicKey;
	public byte[] challenge;
	public S7CryptoContext generatedKey;
	public byte[] sessionKey;
	public byte[] encryptedBlob;
	public long encryptedBytes;
	public long primaryObject;
	public S7CommPlusPacket.S7Value serverSessionVersion;
	public boolean tls;
	public int readIntegritySequence;
	public int writeIntegritySequence;
	
	public enum Family {
		CPU1500(0x00),
		CPU1200(0x01),
		PLCSIM(0x03),
		UNKNOWN(-1);
		
	    private final int family;

	    Family(int code) {
	        this.family = code;
	    }

	    public int code() {
	        return family;
	    }
	    
	    public static Family fromCode(int code) {
	        for (Family type : values()) {
	            if (type.family == code) {
	                return type;
	            }
	        }
	        return UNKNOWN;
	    }
	}
	
	private static int getBlobLength(Family keyFamily) {
	    switch (keyFamily) {
	        case CPU1500:
	        case CPU1200:
	            return 180;
	        case PLCSIM:
	            return 216;
	        default:
	            throw new IllegalArgumentException("Invalid public key family: " + keyFamily);
	    }
	}
	
	public static void deriveKeyId(byte[] key, byte[] keyId, int keyIdOffset) {
	    if (key == null) {
	        throw new IllegalArgumentException("key cannot be null");
	    }

	    if (keyId == null) {
	        throw new IllegalArgumentException("keyId cannot be null");
	    }

	    if (key.length < KEY_PART_LENGTH) {
	        throw new IllegalArgumentException("Key must contain at least " + KEY_PART_LENGTH + " bytes");
	    }

	    if (keyIdOffset < 0 || keyIdOffset + KEY_ID_LENGTH > keyId.length) {
	        throw new IllegalArgumentException(
	                "Key ID destination must have at least " +
	                KEY_ID_LENGTH +
	                " bytes available at offset " +
	                keyIdOffset
	        );
	    }

	    byte[] buffer = new byte[KEY_PART_LENGTH + DERIVE_KEY_ID_MAGIC.length];
	    System.arraycopy(key, 0, buffer, 0, KEY_PART_LENGTH);
	    System.arraycopy(DERIVE_KEY_ID_MAGIC, 0, buffer, KEY_PART_LENGTH, DERIVE_KEY_ID_MAGIC.length);

	    final byte[] digest;

	    try {
	        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
	        digest = sha256.digest(buffer);
	    } catch (NoSuchAlgorithmException e) {
	        throw new IllegalStateException("SHA-256 is unavailable", e);
	    }

	    System.arraycopy(digest, 0, keyId, keyIdOffset, KEY_ID_LENGTH);
	}
	
	public int writeMetadata(byte[] blobData, byte[] publicKey, Family keyFamily) {
		
	    if (blobData == null) {
	        throw new IllegalArgumentException("blobData cannot be null");
	    }

	    if (publicKey == null) {
	        throw new IllegalArgumentException("publicKey cannot be null");
	    }

	    if (keyFamily == null) {
	        throw new IllegalArgumentException("keyFamily cannot be null");
	    }
	    
		if (generatedKey == null) {
			throw new IllegalStateException("The crypto context must be initialized before writing the seed");
		}
	    
	    final int publicKeyLength;

	    switch (keyFamily) {
	        case CPU1500:
	        case CPU1200:
	            publicKeyLength = PUBLIC_KEY_LENGTH_REAL_PLC;
	            break;
	        case PLCSIM:
	            publicKeyLength = PUBLIC_KEY_LENGTH_PLC_SIM;
	            break;
	        default:
	            throw new IllegalArgumentException("Invalid public key family: " + keyFamily);
	    }

	    if (publicKey.length < publicKeyLength) {
	        throw new IllegalArgumentException("The public key (" + publicKey.length + " bytes) is shorter than expected (" + publicKeyLength + " bytes)");
	    }

	    final int metadataLength = 12 * Integer.BYTES;
	    byte[] key = generatedKey.getKey2();
	    		
	    if (blobData.length < metadataLength) {
	        throw new IllegalArgumentException( "Blob buffer must contain at least " + metadataLength + " bytes");
	    }

	    final int blobMagic = 0xFEE1DEAD;
	    final int securityKeyVersion = 1;
	    final int securityLevelLegacyCsi = 1;

	    ByteBuffer blobDword = ByteBuffer.wrap(blobData).order(ByteOrder.LITTLE_ENDIAN);

	    blobDword.putInt(0 * Integer.BYTES, blobMagic);
	    blobDword.putInt(1 * Integer.BYTES, getBlobLength(keyFamily));
	    blobDword.putInt(2 * Integer.BYTES, securityKeyVersion);
	    blobDword.putInt(3 * Integer.BYTES, securityLevelLegacyCsi);

	    final int symmetricKeyIdOffset = 4 * Integer.BYTES;

	    deriveKeyId(key, blobData, symmetricKeyIdOffset);

	    blobDword.putInt(6 * Integer.BYTES, SiemensCsiKeyFlags.getSymmetricKeyFlags(keyFamily));
	    blobDword.putInt(7 * Integer.BYTES, 0);

	    final int publicKeyIdOffset = 8 * Integer.BYTES;

	    deriveKeyId(publicKey, blobData, publicKeyIdOffset);

	    blobDword.putInt(10 * Integer.BYTES, SiemensCsiKeyFlags.getCommPublicKeyFlags(keyFamily));
	    blobDword.putInt(11 * Integer.BYTES, 0);

	    return metadataLength; // 48
	}
	
	public int writeSeed(byte[] blobData, byte[] publicKey, int offset) {
		if (blobData == null) {
			throw new IllegalArgumentException("blobData cannot be null");
		}
		
		if (offset < 0 || offset + SeedTransform.DESTINATION_SIZE > blobData.length) {
			throw new IllegalArgumentException("blobData does not have enough space for the seed at offset " + offset);
		}
		
		if (generatedKey == null) {
			throw new IllegalStateException("The crypto context must be initialized before writing the seed");
		}

		byte[] transform1 = new byte[PreSeedTransform.DESTINATION_SIZE];
		PreSeedTransform.execute(transform1, generatedKey.getKey1());

		byte[] seed = new byte[SeedTransform.DESTINATION_SIZE];
		SeedTransform.execute(seed, publicKey, transform1);
		System.arraycopy(seed, 0, blobData, offset, seed.length);

		deriveKeysAndLookupTable(transform1);
		ChecksumTransform.execute(generatedKey.getChecksum(), generatedKey.getIv(), generatedKey.getLookupTable());

		return offset + seed.length;
	}

	private void deriveKeysAndLookupTable(byte[] transform1) {
		byte[] derived = new byte[KeyDerivationTransform.DESTINATION_SIZE];
		KeyDerivationTransform.execute(derived, transform1);
		System.arraycopy(derived, 0, generatedKey.getChallengeEncryptionKey(), 0, 16);
		System.arraycopy(derived, 16, generatedKey.getChecksumEncryptionKey(), 0, 16);
		byte[] lookupTableKey = Arrays.copyOfRange(derived, 32, 48);
		LutGenerator.execute(generatedKey.getLookupTable(), lookupTableKey);
	}

	public int encryptFullBlocks(byte[] destination, byte[] challenge, int offset) {
		if (generatedKey == null) {
			throw new IllegalStateException("The crypto context must be initialized before encryption");
		}
		if (destination == null) {
			throw new IllegalArgumentException("destination cannot be null");
		}
		if (offset < 0) {
			throw new IllegalArgumentException("offset cannot be negative");
		}
		if (challenge == null || challenge.length < 18) {
			throw new IllegalArgumentException("challenge must contain at least 18 bytes");
		}

		final int blockSize = 16;
		byte[] key2 = generatedKey.getKey2();
		byte[] iv = generatedKey.mutableIv();
		int fullKeyBlocks = key2.length / blockSize;
		int requiredLength = iv.length + blockSize + fullKeyBlocks * blockSize;
		if (destination.length < offset + requiredLength) {
			throw new IllegalArgumentException(
					"destination must have at least " + requiredLength
					+ " bytes available at offset " + offset);
		}

		System.arraycopy(iv, 0, destination, offset, iv.length);
		offset += iv.length;

		byte[] ciphertextBlock = encryptIvBlock(iv);
		xor(ciphertextBlock, challenge, 2);
		System.arraycopy(ciphertextBlock, 0, destination, offset, blockSize);
		offset += blockSize;
		encryptedBytes += blockSize;
		BigIntOperations.rotateLeft31(iv);
		updateChecksum(ciphertextBlock);

		for (int i = 0; i < fullKeyBlocks; ++i) {
			ciphertextBlock = encryptIvBlock(iv);
			xor(ciphertextBlock, key2, i * blockSize);
			System.arraycopy(ciphertextBlock, 0, destination, offset, blockSize);
			offset += blockSize;
			encryptedBytes += blockSize;
			BigIntOperations.rotateLeft31(iv);
			updateChecksum(ciphertextBlock);
		}

		return offset;
	}

	public int encryptFinalBlock(byte[] destination, int offset) {
		if (generatedKey == null) {
			throw new IllegalStateException("The crypto context must be initialized before encryption");
		}
		if (offset < 0) {
			throw new IllegalArgumentException("offset cannot be negative");
		}

		final int blockSize = 16;
		byte[] key2 = generatedKey.getKey2();
		int key2LeftOverLength = key2.length % blockSize;
		int requiredLength = key2LeftOverLength + blockSize;
		if (destination == null || destination.length < offset + requiredLength) {
			throw new IllegalArgumentException(
					"destination must have at least " + requiredLength
					+ " bytes available at offset " + offset);
		}

		int leftOverStartIndex = key2.length - key2LeftOverLength;
		byte[] ciphertextBlock = encryptBlock(
				generatedKey.mutableIv(), generatedKey.getChallengeEncryptionKey());
		for (int i = 0; i < key2LeftOverLength; ++i) {
			ciphertextBlock[i] ^= key2[leftOverStartIndex + i];
		}

		System.arraycopy(ciphertextBlock, 0, destination, offset, key2LeftOverLength);
		encryptedBytes += key2LeftOverLength;
		offset += key2LeftOverLength;

		Arrays.fill(ciphertextBlock, key2LeftOverLength, blockSize, (byte) 0);
		updateChecksum(ciphertextBlock);

		byte[] checksum = generatedKey.getChecksum();
		ByteBuffer checksumDwords = ByteBuffer.wrap(checksum).order(ByteOrder.LITTLE_ENDIAN);
		checksumDwords.putInt(12, checksumDwords.getInt(12) ^ (int) encryptedBytes);
		ChecksumTransform.execute(checksum, checksum, generatedKey.getLookupTable());

		ciphertextBlock = encryptBlock(checksum, generatedKey.getChecksumEncryptionKey());
		System.arraycopy(ciphertextBlock, 0, destination, offset, blockSize);
		offset += blockSize;
		return offset;
	}

	public int encryptFinalBlock(byte[] destination) {
		return encryptFinalBlock(destination, 0);
	}

	private void updateChecksum(byte[] ciphertextBlock) {
		byte[] checksum = generatedKey.getChecksum();
		for (int i = 0; i < checksum.length; ++i) {
			checksum[i] ^= ciphertextBlock[i];
		}
		ChecksumTransform.execute(checksum, checksum, generatedKey.getLookupTable());
	}

	private byte[] encryptIvBlock(byte[] iv) {
		return encryptBlock(iv, generatedKey.getChallengeEncryptionKey());
	}

	private byte[] encryptBlock(byte[] plaintext, byte[] key) {
		try {
			Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
			return cipher.doFinal(plaintext);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("Unable to encrypt the block using AES", e);
		}
	}

	private static void xor(byte[] destination, byte[] source, int sourceOffset) {
		for (int i = 0; i < destination.length; ++i) {
			destination[i] ^= source[sourceOffset + i];
		}
	}

	public long getEncryptedBytes() {
		return encryptedBytes;
	}

	public void extractKey2(byte[] destination) {
		if (generatedKey == null) {
			throw new IllegalStateException("The crypto context must be initialized before extracting key2");
		}

		byte[] key2 = generatedKey.getKey2();
		if (destination == null || destination.length < key2.length) {
			throw new IllegalArgumentException(
					"destination must contain at least " + key2.length + " bytes");
		}

		System.arraycopy(key2, 0, destination, 0, key2.length);
	}

	public static void deriveSessionKey(byte[] sessionKeyDestination, byte[] key, byte[] challenge) {
		if (challenge == null || challenge.length < 18) {
			throw new IllegalArgumentException("challenge must contain at least 18 bytes");
		}
		if (key == null || key.length < 24) {
			throw new IllegalArgumentException("key must contain at least 24 bytes");
		}
		if (sessionKeyDestination == null || sessionKeyDestination.length < 24) {
			throw new IllegalArgumentException("sessionKeyDestination must contain at least 24 bytes");
		}

		byte[] source = new byte[24];
		HarpoFingerprint.fingerprintChallenge(source, challenge);
		System.arraycopy(challenge, 2, source, 8, 16);

		try {
			Mac hmac = Mac.getInstance("HmacSHA256");
			hmac.init(new SecretKeySpec(Arrays.copyOf(key, 24), "HmacSHA256"));
			byte[] digest = hmac.doFinal(source);
			System.arraycopy(digest, 0, sessionKeyDestination, 0, 24);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("HMAC-SHA256 is unavailable", e);
		}
	}

	public byte[] getSessionKey() {
		return sessionKey == null ? null : sessionKey.clone();
	}

	public byte[] calculatePacketDigest(byte[] packetData) {
		if (sessionKey == null) {
			throw new IllegalStateException("The session key must be derived before calculating a packet digest");
		}
		return HarpoPacketDigest.calculateDigest(packetData, sessionKey);
	}
	
	public AuthorizationData(S7CommPlusPacket p) {
		this(p, false);
	}

	public AuthorizationData(S7CommPlusPacket p, boolean tls) {
		this.tls = tls;
		this.primaryObject = decodeBiasedVlq((byte[]) p.requestData.get("object_id_1"));
        if (p.rootObject != null) {
            for (Attribute attribute : p.rootObject.attributes) {
                if (attribute.getId() == SESSION_VERSION) {
                    if (!tls && !(attribute.value instanceof Struct)) {
                        throw new IllegalArgumentException("ServerSessionVersion must be a structure");
                    }
                    this.serverSessionVersion = attribute.value;
                    break;
                }
            }
        }
		if (tls) return;
		if (p.rootObject == null || p.rootObject.attributes.size() < 4
                || !(p.rootObject.attributes.get(0).value instanceof StringValue)
                || !(p.rootObject.attributes.get(3).value instanceof USintArr)) {
            throw new IllegalArgumentException("CreateObject response is missing the public-key descriptor or authentication challenge");
        }
		{
			StringValue publicKey = (StringValue) p.rootObject.attributes.get(0).value;
			USintArr challenge = (USintArr) p.rootObject.attributes.get(3).value;
			this.challenge = challenge.value;
			String[] parts = publicKey.value.split(":", -1);
			this.primaryObject = decodeBiasedVlq((byte[]) p.requestData.get("object_id_1"));
			if (parts.length != expectedArguments || parts[0].isEmpty() || parts[1].isEmpty()) {
				throw new IllegalArgumentException("No or incorrect public key/family string");	
			} else {
				this.publicKeyFamily = parts[0];
				this.family = Family.fromCode(Integer.parseInt(this.publicKeyFamily));
                if (this.family == Family.UNKNOWN)
                    throw new IllegalArgumentException("Unsupported PLC public-key family: " + this.publicKeyFamily);
				this.publicKeyString = parts[1];
				try {
					this.actualPublicKey = PublicKeyLoader.read(this.publicKeyFamily, this.publicKeyString);
				} catch (IOException e) {
					throw new IllegalStateException("Cannot load PLC public key: family=" + this.publicKeyFamily
                        + ", keyId=" + this.publicKeyString + ": " + e.getMessage(), e);
				}
			}
		}
	}

	public void authenticate() {
		this.generatedKey = new S7CryptoContext(null, null, DESTINATION_SIZE); // generate keys
		this.encryptedBlob = new byte[180];

		int offset = writeMetadata(this.encryptedBlob, this.actualPublicKey, this.family); // gets key2 afterwards
		offset = writeSeed(this.encryptedBlob, this.actualPublicKey, offset); // write seed
		offset = encryptFullBlocks(this.encryptedBlob, this.challenge, offset); // encrypt blocks
		offset = encryptFinalBlock(this.encryptedBlob, offset); // encrypt remainder and final checksum

		this.sessionKey = new byte[24];
		byte[] key2 = new byte[24];
		extractKey2(key2);
		deriveSessionKey(this.sessionKey, key2, this.challenge);
	}
	
	public static long decodeBiasedVlq(byte[] bytes) {
	    long value = 0;

	    for (byte item : bytes) {
	        value = (value << 7) | (item & 0x7F);
	    }

	    return value;
	}
}

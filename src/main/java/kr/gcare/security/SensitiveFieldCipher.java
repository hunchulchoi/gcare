package kr.gcare.security;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.core.env.Environment;

public final class SensitiveFieldCipher {
    private static final int FORMAT_VERSION = 1;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int MAX_TEXT_BYTES = 32768;
    // Bound in-memory buffers; operating upload limits remain explicit deployment policy.
    public static final int MAX_BINARY_BYTES = 20 * 1024 * 1024;
    private final Environment environment;
    private final SecureRandom random = new SecureRandom();

    public SensitiveFieldCipher(Environment environment) {
        this.environment = environment;
    }

    public byte[] encrypt(String plaintext, String recordId, String ownerId, String field) {
        if (plaintext == null) return null;
        byte[] clear = null;
        try {
            if (plaintext.length() > MAX_TEXT_BYTES) throw new IllegalArgumentException();
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(plaintext));
            if (encoded.remaining() > MAX_TEXT_BYTES) throw new IllegalArgumentException();
            clear = new byte[encoded.remaining()];
            encoded.get(clear);
            return encryptPacket(clear, recordId, ownerId, field, MAX_TEXT_BYTES);
        } catch (IOException | GeneralSecurityException | IllegalArgumentException failure) {
            throw new SensitiveDataException();
        } finally {
            if (clear != null) Arrays.fill(clear, (byte) 0);
        }
    }

    public String decrypt(byte[] packet, String recordId, String ownerId, String field) {
        if (packet == null) return null;
        byte[] clear = null;
        try {
            clear = decryptPacket(packet, recordId, ownerId, field, MAX_TEXT_BYTES);
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(clear)).toString();
        } catch (IOException | GeneralSecurityException | IllegalArgumentException failure) {
            throw new SensitiveDataException();
        } finally {
            if (clear != null) Arrays.fill(clear, (byte) 0);
        }
    }

    public byte[] encryptBytes(byte[] plaintext, String recordId, String ownerId, String field) {
        if (plaintext == null) return null;
        try { return encryptPacket(plaintext, recordId, ownerId, field, MAX_BINARY_BYTES); }
        catch (IOException | GeneralSecurityException | IllegalArgumentException failure) { throw new SensitiveDataException(); }
    }

    public byte[] decryptBytes(byte[] packet, String recordId, String ownerId, String field) {
        if (packet == null) return null;
        try { return decryptPacket(packet, recordId, ownerId, field, MAX_BINARY_BYTES); }
        catch (IOException | GeneralSecurityException | IllegalArgumentException failure) { throw new SensitiveDataException(); }
    }

    private byte[] encryptPacket(byte[] clear, String recordId, String ownerId, String field, int limit)
            throws IOException, GeneralSecurityException {
        if (clear.length > limit) throw new IllegalArgumentException();
        String keyId = environment.getProperty("gcare.crypto.active-key-id");
        validateKeyId(keyId);
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        Cipher cipher = createCipher(Cipher.ENCRYPT_MODE, keyId, nonce);
        cipher.updateAAD(context(keyId, recordId, ownerId, field));
        byte[] ciphertext = cipher.doFinal(clear);
        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(packet);
        output.writeByte(FORMAT_VERSION);
        output.writeUTF(keyId);
        output.write(nonce);
        output.write(ciphertext);
        return packet.toByteArray();
    }

    private byte[] decryptPacket(byte[] packet, String recordId, String ownerId, String field, int limit)
            throws IOException, GeneralSecurityException {
        if (packet.length > limit + 128) throw new IllegalArgumentException();
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(packet));
        if (input.readUnsignedByte() != FORMAT_VERSION) throw new IllegalArgumentException();
        String keyId = input.readUTF();
        validateKeyId(keyId);
        byte[] nonce = new byte[NONCE_BYTES];
        input.readFully(nonce);
        if (input.available() < TAG_BITS / 8 || input.available() > limit + TAG_BITS / 8) {
            throw new IllegalArgumentException();
        }
        byte[] ciphertext = new byte[input.available()];
        input.readFully(ciphertext);
        Cipher cipher = createCipher(Cipher.DECRYPT_MODE, keyId, nonce);
        cipher.updateAAD(context(keyId, recordId, ownerId, field));
        return cipher.doFinal(ciphertext);
    }

    private Cipher createCipher(int mode, String keyId, byte[] nonce) throws GeneralSecurityException {
        String encoded = environment.getProperty("gcare.crypto.key." + keyId);
        if (encoded == null) throw new IllegalArgumentException();
        byte[] key = Base64.getDecoder().decode(encoded);
        try {
            if (key.length != 32) throw new IllegalArgumentException();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, nonce));
            return cipher;
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private byte[] context(String keyId, String recordId, String ownerId, String field) throws IOException {
        if (recordId == null || recordId.isEmpty() || recordId.length() > 255
                || ownerId == null || ownerId.isEmpty() || ownerId.length() > 255
                || field == null || !field.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException();
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.writeUTF("gcare-sensitive-field");
        output.writeByte(FORMAT_VERSION);
        output.writeUTF(keyId);
        output.writeUTF(recordId);
        output.writeUTF(ownerId);
        output.writeUTF(field);
        return bytes.toByteArray();
    }

    private void validateKeyId(String keyId) {
        if (keyId == null || !keyId.matches("[a-z0-9]{1,32}")) throw new IllegalArgumentException();
    }
}

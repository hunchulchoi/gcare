package kr.gcare.security;

import java.util.Arrays;
import java.util.Base64;
import java.security.SecureRandom;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.Assert.*;

public class SensitiveFieldCipherTest {
    private MockEnvironment environment;
    private SensitiveFieldCipher cipher;

    @Before public void setUp() {
        environment = new MockEnvironment().withProperty("gcare.crypto.active-key-id", "v1")
            .withProperty("gcare.crypto.key.v1", randomKey());
        cipher = new SensitiveFieldCipher(environment);
    }

    private String randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    @Test public void unicodeRoundTripAndFreshNonce() {
        String text = "검증용 문자열: 가나다 😀\n둘째 줄";
        byte[] first = cipher.encrypt(text, "child-1", "owner-1", "allergy");
        byte[] second = cipher.encrypt(text, "child-1", "owner-1", "allergy");
        assertFalse(Arrays.equals(first, second));
        assertEquals(text, cipher.decrypt(first, "child-1", "owner-1", "allergy"));
        assertEquals(text, cipher.decrypt(second, "child-1", "owner-1", "allergy"));
    }

    @Test public void rejectsOtherRecordOwnerFieldAndTampering() {
        byte[] packet = cipher.encrypt("synthetic", "child-1", "owner-1", "allergy");
        assertThrows(SensitiveDataException.class, () -> cipher.decrypt(packet, "child-2", "owner-1", "allergy"));
        assertThrows(SensitiveDataException.class, () -> cipher.decrypt(packet, "child-1", "owner-2", "allergy"));
        assertThrows(SensitiveDataException.class, () -> cipher.decrypt(packet, "child-1", "owner-1", "medication"));
        packet[packet.length - 1] ^= 1;
        SensitiveDataException failure = assertThrows(SensitiveDataException.class,
            () -> cipher.decrypt(packet, "child-1", "owner-1", "allergy"));
        assertEquals("Sensitive data protection is unavailable", failure.getMessage());
        assertNull(failure.getCause());
    }

    @Test public void retainsOldKeyReadsAfterActiveKeyChanges() {
        byte[] packet = cipher.encrypt("old", "child-1", "owner-1", "notes");
        environment.setProperty("gcare.crypto.key.v2", randomKey());
        environment.setProperty("gcare.crypto.active-key-id", "v2");
        assertEquals("old", cipher.decrypt(packet, "child-1", "owner-1", "notes"));
        byte[] second = cipher.encrypt("new", "child-1", "owner-1", "notes");
        assertEquals("new", cipher.decrypt(second, "child-1", "owner-1", "notes"));
        environment.setProperty("gcare.crypto.key.v1", randomKey());
        assertThrows(SensitiveDataException.class, () -> cipher.decrypt(packet, "child-1", "owner-1", "notes"));
    }

    @Test public void missingInvalidKeysAndPacketsFailClosed() {
        SensitiveFieldCipher missing = new SensitiveFieldCipher(new MockEnvironment());
        assertThrows(SensitiveDataException.class, () -> missing.encrypt("x", "c", "o", "notes"));
        environment.setProperty("gcare.crypto.key.v1", "invalid-base64!");
        assertThrows(SensitiveDataException.class, () -> cipher.encrypt("x", "c", "o", "notes"));
        environment.setProperty("gcare.crypto.key.v1", Base64.getEncoder().encodeToString(new byte[16]));
        assertThrows(SensitiveDataException.class, () -> cipher.encrypt("x", "c", "o", "notes"));
        assertThrows(SensitiveDataException.class, () -> cipher.decrypt(new byte[0], "c", "o", "notes"));
        assertThrows(SensitiveDataException.class, () -> cipher.decrypt(new byte[33000], "c", "o", "notes"));
    }

    @Test public void nullEmptyUnicodeAndByteLimitsRemainDistinct() {
        assertNull(cipher.encrypt(null, "c", "o", "notes"));
        assertNull(cipher.decrypt(null, "c", "o", "notes"));
        assertEquals("", cipher.decrypt(cipher.encrypt("", "c", "o", "notes"), "c", "o", "notes"));
        char[] letters = new char[32768];
        Arrays.fill(letters, 'a');
        String limit = new String(letters);
        assertEquals(limit, cipher.decrypt(cipher.encrypt(limit, "c", "o", "notes"), "c", "o", "notes"));
        assertThrows(SensitiveDataException.class, () -> cipher.encrypt(limit + "a", "c", "o", "notes"));
        Arrays.fill(letters, '가');
        assertThrows(SensitiveDataException.class, () -> cipher.encrypt(new String(letters), "c", "o", "notes"));
        assertThrows(SensitiveDataException.class, () -> cipher.encrypt("\uD800", "c", "o", "notes"));
    }
    @Test public void binaryFileRoundTripPreservesInputAndRejectsWrongContext() {
        byte[] content=new byte[1024*1024];new SecureRandom().nextBytes(content);byte[] original=content.clone();
        byte[] packet=cipher.encryptBytes(content,"credential-1","owner-1","credentialContent");
        assertArrayEquals(original,content);
        assertArrayEquals(original,cipher.decryptBytes(packet,"credential-1","owner-1","credentialContent"));
        assertFalse(Arrays.equals(packet,cipher.encryptBytes(content,"credential-1","owner-1","credentialContent")));
        assertThrows(SensitiveDataException.class,()->cipher.decryptBytes(packet,"credential-2","owner-1","credentialContent"));
        assertThrows(SensitiveDataException.class,()->cipher.decryptBytes(packet,"credential-1","other-owner","credentialContent"));
        packet[packet.length-1]^=1;
        assertThrows(SensitiveDataException.class,()->cipher.decryptBytes(packet,"credential-1","owner-1","credentialContent"));
    }
    @Test public void binaryLimitAndTextLimitRemainIndependent() {
        assertNull(cipher.encryptBytes(null,"c","o","credentialContent"));
        assertNull(cipher.decryptBytes(null,"c","o","credentialContent"));
        byte[] content=new byte[32769];Arrays.fill(content,(byte)'a');
        byte[] packet=cipher.encryptBytes(content,"c","o","credentialContent");
        assertArrayEquals(content,cipher.decryptBytes(packet,"c","o","credentialContent"));
        assertThrows(SensitiveDataException.class,()->cipher.decrypt(packet,"c","o","credentialContent"));
        assertThrows(SensitiveDataException.class,()->cipher.encryptBytes(new byte[20*1024*1024+1],"c","o","credentialContent"));
        byte[] textPacket=cipher.encrypt("합성 텍스트","c","o","notes");
        assertArrayEquals("합성 텍스트".getBytes(java.nio.charset.StandardCharsets.UTF_8),cipher.decryptBytes(textPacket,"c","o","notes"));
        byte[] invalidUtf8=cipher.encryptBytes(new byte[]{(byte)255},"c","o","notes");
        assertThrows(SensitiveDataException.class,()->cipher.decrypt(invalidUtf8,"c","o","notes"));
    }
}

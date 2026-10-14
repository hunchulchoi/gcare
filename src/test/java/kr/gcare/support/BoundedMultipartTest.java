package kr.gcare.support;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import org.junit.Test;
import org.springframework.mock.web.MockMultipartFile;

public class BoundedMultipartTest {
    @Test public void readsExactLimit() throws Exception {
        byte[] payload="abcd".getBytes(StandardCharsets.UTF_8);
        byte[] read=BoundedMultipart.read(new MockMultipartFile("file","a.txt","text/plain",payload),4);
        assertArrayEquals(payload,read);
    }

    @Test(expected=BoundedMultipart.TooLarge.class)
    public void rejectsOverLimit() throws Exception {
        BoundedMultipart.read(new MockMultipartFile("file","a.txt","text/plain","abcde".getBytes(StandardCharsets.UTF_8)),4);
    }

    @Test(expected=BoundedMultipart.Unavailable.class)
    public void rejectsNullFile() throws Exception {
        BoundedMultipart.read(null,4);
    }
}

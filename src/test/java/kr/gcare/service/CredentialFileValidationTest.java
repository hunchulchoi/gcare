package kr.gcare.service;

import org.junit.Test;
import java.util.Arrays;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.Assert.*;

public class CredentialFileValidationTest {
    private CredentialFileValidation validator(MockEnvironment env) { return new CredentialFileValidation(env); }
    private MockEnvironment policy() { return new MockEnvironment().withProperty("gcare.credential.allowed-formats","PDF,JPEG,PNG")
        .withProperty("gcare.credential.max-bytes","4096").withProperty("gcare.credential.image-max-pixels","100"); }
    private byte[] image(String format,int width,int height){return kr.gcare.support.TestImages.bytes(format,width,height);}
    private byte[] pdf() { return "%PDF-1.7\nsynthetic\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII); }
    @Test public void detectsActualSignatureAndMatchesExtension() {
        assertEquals("application/pdf",validator(policy()).validate("합성.PDF","application/pdf",pdf()));
        assertEquals("image/png",validator(policy()).validate("synthetic.png","application/octet-stream",image("png",2,2)));
        assertEquals("image/jpeg",validator(policy()).validate("synthetic.jpg","image/jpeg",image("jpeg",2,2)));
    }
    @Test public void policiesMustBeExplicitAndInsideTechnicalLimit() {
        assertEquals(503,assertThrows(CredentialFailure.class,()->validator(new MockEnvironment()).validate("file.pdf","application/pdf",pdf())).getStatus());
        assertEquals(503,assertThrows(CredentialFailure.class,()->validator(policy().withProperty("gcare.credential.allowed-formats","PDF,EXE"))
            .validate("file.pdf","application/pdf",pdf())).getStatus());
        assertEquals(503,assertThrows(CredentialFailure.class,()->validator(policy().withProperty("gcare.credential.max-bytes","20971521"))
            .validate("file.pdf","application/pdf",pdf())).getStatus());
    }
    @Test public void filenamePathsAndHeaderControlsAreRejected() {
        for(String name:new String[]{"../file.pdf","folder/file.pdf","C:\\fakepath\\file.pdf","name\r\n.pdf","name\u0000.pdf"})
            assertEquals(400,assertThrows(CredentialFailure.class,()->validator(policy()).validate(name,"application/pdf",pdf())).getStatus());
    }
    @Test public void extensionMimeAndSignatureSpoofsAreRejected() {
        for(String name:new String[]{"script.html","fake.png","fake.pdf.exe","pdf"})
            assertEquals(400,assertThrows(CredentialFailure.class,()->validator(policy()).validate(name,"application/pdf",pdf())).getStatus());
        assertEquals(400,assertThrows(CredentialFailure.class,()->validator(policy()).validate("file.pdf","image/png",pdf())).getStatus());
        assertEquals(400,assertThrows(CredentialFailure.class,()->validator(policy()).validate("file.pdf","application/pdf",new byte[]{1,2,3})).getStatus());
        assertEquals(400,assertThrows(CredentialFailure.class,()->validator(policy().withProperty("gcare.credential.allowed-formats","PNG"))
            .validate("file.pdf","application/pdf",pdf())).getStatus());
    }
    @Test public void emptyAndOversizedFilesAreRejectedBeforeDetection() {
        assertEquals(400,assertThrows(CredentialFailure.class,()->validator(policy()).validate("file.pdf","application/pdf",new byte[0])).getStatus());
        assertEquals(413,assertThrows(CredentialFailure.class,()->validator(policy().withProperty("gcare.credential.max-bytes","10"))
            .validate("file.pdf","application/pdf",pdf())).getStatus());
    }
    @Test public void imageHeadersAloneAndTruncatedBodiesAreNotDecodableEvidence() {
        for(byte[] bytes:new byte[][]{new byte[]{(byte)137,80,78,71,13,10,26,10,0},new byte[]{(byte)255,(byte)216,(byte)255,0}}) {
            String format=bytes[0]==(byte)137?"png":"jpg";
            assertEquals(400,assertThrows(CredentialFailure.class,()->validator(policy()).validate("file."+format,"application/octet-stream",bytes)).getStatus());
        }
    }

    @Test public void imagePixelPolicyIsExplicitAndCheckedBeforeRasterAllocation(){
        for(String value:new String[]{"", "0", "-1", "16777217", "not-a-number"})assertEquals(503,assertThrows(CredentialFailure.class,()->validator(policy().withProperty("gcare.credential.image-max-pixels",value)).validate("file.png","image/png",image("png",2,2))).getStatus());
        assertEquals(413,assertThrows(CredentialFailure.class,()->validator(policy().withProperty("gcare.credential.image-max-pixels","3")).validate("file.png","image/png",image("png",2,2))).getStatus());
        assertEquals("image/png",validator(policy().withProperty("gcare.credential.image-max-pixels","4")).validate("file.png","image/png",image("png",2,2)));
        byte[] huge=image("png",2,2);java.nio.ByteBuffer.wrap(huge).putInt(16,Integer.MAX_VALUE).putInt(20,Integer.MAX_VALUE);
        java.util.zip.CRC32 crc=new java.util.zip.CRC32();crc.update(huge,12,17);java.nio.ByteBuffer.wrap(huge).putInt(29,(int)crc.getValue());
        assertEquals(413,assertThrows(CredentialFailure.class,()->validator(policy()).validate("file.png","image/png",huge)).getStatus());
    }
    @Test public void pdfOnlyPolicyDoesNotRequireImageConfiguration(){
        MockEnvironment env=new MockEnvironment().withProperty("gcare.credential.allowed-formats","PDF").withProperty("gcare.credential.max-bytes","4096");assertEquals("application/pdf",validator(env).validate("file.pdf","application/pdf",pdf()));assertNull(validator(env).settings().get("maxImagePixels"));
        assertEquals(100L,validator(policy()).settings().get("maxImagePixels"));
    }
    @Test public void decoderFailuresAndPrematureImageEndAreRejected(){
        for(String format:new String[]{"png","jpeg"}){byte[] bytes=image(format,4,4);byte[] truncated=Arrays.copyOf(bytes,bytes.length/2);
            assertEquals(400,assertThrows(CredentialFailure.class,()->validator(policy()).validate("file."+(format.equals("jpeg")?"jpg":"png"),"application/octet-stream",truncated)).getStatus());
        }
    }

    @Test public void corruptedPngChunkChecksumCannotPassDecoderValidation(){
        byte[] bytes=image("png",2,2);bytes[29]^=1;
        assertEquals(400,assertThrows(CredentialFailure.class,()->validator(policy()).validate("file.png","image/png",bytes)).getStatus());
    }
    private byte[] chunk(String type,byte[] data){
        java.nio.ByteBuffer result=java.nio.ByteBuffer.allocate(data.length+12);result.putInt(data.length).put(type.getBytes(java.nio.charset.StandardCharsets.US_ASCII)).put(data);
        java.util.zip.CRC32 crc=new java.util.zip.CRC32();crc.update(result.array(),4,data.length+4);result.putInt((int)crc.getValue());return result.array();
    }
    private byte[] insert(byte[] image,int offset,byte[] chunk){
        byte[] result=new byte[image.length+chunk.length];System.arraycopy(image,0,result,0,offset);System.arraycopy(chunk,0,result,offset,chunk.length);System.arraycopy(image,offset,result,offset+chunk.length,image.length-offset);return result;
    }
    @Test public void pngChunkBoundsOrderingAndTerminalBytesAreChecked(){
        byte[] bytes=image("png",2,2),huge=bytes.clone();java.nio.ByteBuffer.wrap(huge).putInt(33,-1);
        byte[] trailing=Arrays.copyOf(bytes,bytes.length+1);
        byte[] duplicate=insert(bytes,33,Arrays.copyOfRange(bytes,8,33));
        byte[] noEnd=Arrays.copyOf(bytes,bytes.length-12);
        for(byte[] invalid:new byte[][]{huge,trailing,duplicate,noEnd,
                insert(bytes,33,chunk("ABCD",new byte[0])),insert(bytes,33,chunk("abca",new byte[0])),
                insert(bytes,33,chunk("PLTE",new byte[769])),insert(bytes,bytes.length-12,chunk("PLTE",new byte[3]))})
            assertEquals(400,assertThrows(CredentialFailure.class,()->validator(policy()).validate("file.png","image/png",invalid)).getStatus());
        assertEquals("image/png",validator(policy()).validate("file.png","image/png",insert(bytes,33,chunk("vpAg",new byte[]{1,2,3}))));
    }

}

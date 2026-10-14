package kr.gcare.support;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
/** Generate small decodable synthetic images; never use user documents in tests. */
public final class TestImages {
    private TestImages(){}
    public static byte[] bytes(String format,int width,int height){
        BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        try{ByteArrayOutputStream output=new ByteArrayOutputStream();if(!ImageIO.write(image,format,output))throw new AssertionError("Image writer unavailable");return output.toByteArray();}
        catch(IOException failure){throw new AssertionError(failure);}finally{image.flush();}
    }
}

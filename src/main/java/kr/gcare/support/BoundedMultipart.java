package kr.gcare.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import org.springframework.web.multipart.MultipartFile;

/** Bounded multipart body reader shared by upload endpoints. */
public final class BoundedMultipart {
    private BoundedMultipart() {}

    public static final class TooLarge extends RuntimeException {
        private static final long serialVersionUID=1L;
    }
    public static final class Unavailable extends RuntimeException {
        private static final long serialVersionUID=1L;
        public Unavailable(){}
        public Unavailable(Throwable cause){super(cause);}
    }

    public static byte[] read(MultipartFile file,long maxBytes) {
        if(file==null||maxBytes<0)throw new Unavailable();
        try(InputStream input=file.getInputStream();ByteArrayOutputStream output=new ByteArrayOutputStream()) {
            byte[] buffer=new byte[8192];
            try {
                int count;
                while((count=input.read(buffer))!=-1){
                    if((long)output.size()+count>maxBytes)throw new TooLarge();
                    output.write(buffer,0,count);
                }
                return output.toByteArray();
            } finally {Arrays.fill(buffer,(byte)0);}
        } catch(TooLarge failure){throw failure;}
        catch(IOException failure){throw new Unavailable(failure);}
    }
}

package kr.gcare.service;

import java.util.*;
import java.io.*;
import java.awt.image.*;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import kr.gcare.security.SensitiveFieldCipher;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class CredentialFileValidation {
    public static final long MAX_IMAGE_PIXELS=16777216L;
    private final Environment environment;
    public CredentialFileValidation(Environment environment) { this.environment=environment; }

    public String validate(String filename,String declaredType,byte[] content) {
        Set<String> allowed=allowedFormats();long max=maxBytes();Long imageLimit=hasImages(allowed)?maxImagePixels():null;
        if(filename==null||filename.isEmpty()||filename.lastIndexOf('.')<=0||filename.length()>255||filename.contains("/")||filename.contains("\\")
                ||!StandardCharsets.UTF_8.newEncoder().canEncode(filename))throw new CredentialFailure(400,"INVALID_CREDENTIAL_FILENAME");
        for(int i=0;i<filename.length();i++)if(Character.isISOControl(filename.charAt(i)))
            throw new CredentialFailure(400,"INVALID_CREDENTIAL_FILENAME");
        if(content==null||content.length==0)throw new CredentialFailure(400,"EMPTY_CREDENTIAL_FILE");
        if(content.length>max)throw new CredentialFailure(413,"CREDENTIAL_FILE_TOO_LARGE");
        String format=detect(content);String extension=filename.substring(filename.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        boolean extensionMatches="PDF".equals(format)&&"pdf".equals(extension)||"PNG".equals(format)&&"png".equals(extension)
            ||"JPEG".equals(format)&&("jpg".equals(extension)||"jpeg".equals(extension));
        if(format==null||!allowed.contains(format)||!extensionMatches)throw new CredentialFailure(400,"INVALID_CREDENTIAL_FORMAT");
        String mediaType="PDF".equals(format)?"application/pdf":"PNG".equals(format)?"image/png":"image/jpeg";
        if(declaredType!=null&&!declaredType.isEmpty()&&!"application/octet-stream".equals(declaredType)&&!mediaType.equals(declaredType))
            throw new CredentialFailure(400,"INVALID_CREDENTIAL_FORMAT");
        if(!"PDF".equals(format))validateImage(content,format,imageLimit);
        return mediaType;
    }
    public long maxBytes() {
        String configured=environment.getProperty("gcare.credential.max-bytes");
        try { long value=Long.parseLong(configured);
            if(value<1||value>SensitiveFieldCipher.MAX_BINARY_BYTES)throw new NumberFormatException();return value;
        } catch(NumberFormatException failure) { throw new CredentialFailure(503,"CREDENTIAL_UPLOAD_POLICY_UNAVAILABLE"); }
    }
    public long maxImagePixels(){
        try{long value=Long.parseLong(environment.getProperty("gcare.credential.image-max-pixels"));if(value<1||value>MAX_IMAGE_PIXELS)throw new NumberFormatException();return value;}
        catch(NumberFormatException failure){throw new CredentialFailure(503,"CREDENTIAL_UPLOAD_POLICY_UNAVAILABLE");}
    }
    private boolean hasImages(Set<String> formats){return formats.contains("PNG")||formats.contains("JPEG");}
    public Map<String,Object> settings(){Set<String> formats=allowedFormats();Map<String,Object> result=new LinkedHashMap<>();result.put("formats",new ArrayList<>(formats));result.put("maxBytes",maxBytes());result.put("maxImagePixels",hasImages(formats)?maxImagePixels():null);return result;}
    private void validateImage(byte[] content,String format,long maxPixels){
        // shortcut: only the first image is decoded; add complete frame/metadata inspection before releasing quarantined evidence.
        if("PNG".equals(format))validatePngChunks(content);
        ImageReader reader=null;BufferedImage image=null;
        try(MemoryCacheImageInputStream input=new MemoryCacheImageInputStream(new ByteArrayInputStream(content))){
            Iterator<ImageReader> readers=ImageIO.getImageReaders(input);if(!readers.hasNext())throw new CredentialFailure(400,"INVALID_CREDENTIAL_IMAGE");
            reader=readers.next();if(!format.equalsIgnoreCase(reader.getFormatName()))throw new CredentialFailure(400,"INVALID_CREDENTIAL_IMAGE");
            final boolean[] warning={false};reader.addIIOReadWarningListener((source,message)->warning[0]=true);reader.setInput(input,true,true);
            int width=reader.getWidth(0),height=reader.getHeight(0);
            if(width<1||height<1)throw new CredentialFailure(400,"INVALID_CREDENTIAL_IMAGE");
            if((long)width*height>maxPixels)throw new CredentialFailure(413,"CREDENTIAL_IMAGE_TOO_LARGE");
            image=reader.read(0);if(image==null||warning[0]||image.getWidth()!=width||image.getHeight()!=height)throw new CredentialFailure(400,"INVALID_CREDENTIAL_IMAGE");
        }catch(IOException|IllegalArgumentException failure){throw new CredentialFailure(400,"INVALID_CREDENTIAL_IMAGE");}
        finally{
            if(image!=null){DataBuffer data=image.getRaster().getDataBuffer();for(int bank=0;bank<data.getNumBanks();bank++)for(int index=0;index<data.getSize();index++)data.setElem(bank,index,0);image.flush();}
            if(reader!=null)reader.dispose();
        }
    }
    private void validatePngChunks(byte[] content){
        boolean header=false,palette=false,data=false,dataEnded=false;
        int offset=8;
        while(offset<content.length){
            if(content.length-offset<12)throw invalidImage();
            long declared=unsignedInt(content,offset);
            if(declared>content.length-offset-12)throw invalidImage();
            int length=(int)declared,next=offset+length+12;
            for(int index=offset+4;index<offset+8;index++){
                int letter=content[index]&255;
                if(!(letter>='A'&&letter<='Z'||letter>='a'&&letter<='z'))throw invalidImage();
            }
            if((content[offset+6]&32)!=0)throw invalidImage();
            String type=new String(content,offset+4,4,StandardCharsets.US_ASCII);
            CRC32 crc=new CRC32();crc.update(content,offset+4,length+4);
            if(crc.getValue()!=unsignedInt(content,offset+length+8))throw invalidImage();
            if(!header&&!"IHDR".equals(type))throw invalidImage();
            if("IHDR".equals(type)){
                if(header||length!=13)throw invalidImage();header=true;
            }else if("PLTE".equals(type)){
                if(palette||data||length<3||length>768||length%3!=0)throw invalidImage();palette=true;
            }else if("IDAT".equals(type)){
                if(dataEnded)throw invalidImage();data=true;
            }else if("IEND".equals(type)){
                if(!data||length!=0||next!=content.length)throw invalidImage();return;
            }else if((content[offset+4]&32)==0)throw invalidImage();
            if(data&&!"IDAT".equals(type))dataEnded=true;
            offset=next;
        }
        throw invalidImage();
    }
    private long unsignedInt(byte[] content,int offset){
        return ((long)(content[offset]&255)<<24)|((long)(content[offset+1]&255)<<16)|((long)(content[offset+2]&255)<<8)|(content[offset+3]&255);
    }
    private CredentialFailure invalidImage(){return new CredentialFailure(400,"INVALID_CREDENTIAL_IMAGE");}
    private Set<String> allowedFormats() {
        String configured=environment.getProperty("gcare.credential.allowed-formats");
        if(configured==null||configured.trim().isEmpty())throw new CredentialFailure(503,"CREDENTIAL_UPLOAD_POLICY_UNAVAILABLE");
        Set<String> result=new LinkedHashSet<>();
        for(String part:configured.split(",",-1)) {
            String value=part.trim();
            if(!Arrays.asList("PDF","PNG","JPEG").contains(value)||!result.add(value))
                throw new CredentialFailure(503,"CREDENTIAL_UPLOAD_POLICY_UNAVAILABLE");
        }
        return result;
    }
    private String detect(byte[] content) {
        if(startsWith(content,new byte[]{37,80,68,70,45}))return "PDF";
        if(startsWith(content,new byte[]{(byte)137,80,78,71,13,10,26,10}))return "PNG";
        if(startsWith(content,new byte[]{(byte)255,(byte)216,(byte)255}))return "JPEG";
        return null;
    }
    private boolean startsWith(byte[] content,byte[] signature) {
        if(content.length<signature.length)return false;
        for(int i=0;i<signature.length;i++)if(content[i]!=signature[i])return false;return true;
    }
}

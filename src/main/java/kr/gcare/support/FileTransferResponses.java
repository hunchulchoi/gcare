package kr.gcare.support;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import javax.servlet.http.HttpServletResponse;

/** Shared attachment and Excel-friendly CSV download/parse helpers. */
public final class FileTransferResponses {
    private FileTransferResponses() {}

    public static void attachment(HttpServletResponse response,String mediaType,String filename,byte[] body) throws IOException {
        if(response==null||body==null)throw new IllegalArgumentException("response/body required");
        String type=mediaType==null||mediaType.trim().isEmpty()?"application/octet-stream":mediaType.trim();
        if(!type.toLowerCase(Locale.ROOT).contains("charset=")&&type.toLowerCase(Locale.ROOT).startsWith("text/"))
            type=type+";charset=UTF-8";
        response.setStatus(HttpServletResponse.SC_OK);
        response.setHeader("Cache-Control","no-store");
        response.setHeader("Content-Disposition",contentDisposition(filename==null||filename.trim().isEmpty()?"download":filename.trim()));
        response.setContentType(type);
        response.setContentLength(body.length);
        OutputStream out=response.getOutputStream();
        out.write(body);
        out.flush();
    }

    public static void excelCsv(HttpServletResponse response,String filenameBase,List<String> headers,List<? extends List<String>> rows) throws IOException {
        if(headers==null||rows==null)throw new IllegalArgumentException("headers/rows required");
        String base=filenameBase==null||filenameBase.trim().isEmpty()?"export":filenameBase.trim();
        if(!base.toLowerCase(Locale.ROOT).endsWith(".csv"))base=base+".csv";
        StringBuilder text=new StringBuilder();
        text.append(csvLine(headers)).append("\r\n");
        for(List<String> row:rows)text.append(csvLine(row)).append("\r\n");
        byte[] bom=new byte[]{(byte)0xEF,(byte)0xBB,(byte)0xBF};
        byte[] payload=text.toString().getBytes(StandardCharsets.UTF_8);
        byte[] body=new byte[bom.length+payload.length];
        System.arraycopy(bom,0,body,0,bom.length);
        System.arraycopy(payload,0,body,bom.length,payload.length);
        attachment(response,"text/csv",base,body);
    }

    public static String contentDisposition(String filename) {
        String clean=basename(filename).replace("\r","").replace("\n","");
        if(clean.isEmpty())clean="download";
        String ascii=asciiFallback(clean);
        String encoded;
        try{encoded=URLEncoder.encode(clean,StandardCharsets.UTF_8.name()).replace("+","%20");}
        catch(java.io.UnsupportedEncodingException failure){throw new IllegalStateException(failure);}
        return "attachment; filename=\""+ascii.replace("\\","\\\\").replace("\"","\\\"")+"\"; filename*=UTF-8''"+encoded;
    }

    public static String csvCell(String value) {
        String cell=value==null?"":value;
        return "\""+cell.replace("\"","\"\"")+"\"";
    }

    public static String csvLine(List<String> cells) {
        if(cells==null||cells.isEmpty())return "";
        StringBuilder line=new StringBuilder();
        for(int i=0;i<cells.size();i++){if(i>0)line.append(',');line.append(csvCell(cells.get(i)));}
        return line.toString();
    }

    /** Parse UTF-8 Excel CSV body. Strips leading BOM. Returns data rows only after optional header. */
    public static List<List<String>> parseExcelCsv(byte[] body,boolean skipHeader) {
        if(body==null)return Collections.emptyList();
        int offset=0;
        if(body.length>=3&&(body[0]&0xff)==0xEF&&(body[1]&0xff)==0xBB&&(body[2]&0xff)==0xBF)offset=3;
        String text=new String(body,offset,body.length-offset,StandardCharsets.UTF_8);
        List<List<String>> rows=new ArrayList<>();
        StringBuilder cell=new StringBuilder();
        List<String> line=new ArrayList<>();
        boolean quoted=false;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(quoted){
                if(c=='"'){
                    if(i+1<text.length()&&text.charAt(i+1)=='"'){cell.append('"');i++;}
                    else quoted=false;
                } else cell.append(c);
                continue;
            }
            if(c=='"'){quoted=true;continue;}
            if(c==','){line.add(cell.toString());cell.setLength(0);continue;}
            if(c=='\r')continue;
            if(c=='\n'){line.add(cell.toString());cell.setLength(0);if(!isBlankRow(line))rows.add(line);line=new ArrayList<>();continue;}
            cell.append(c);
        }
        if(cell.length()>0||!line.isEmpty()){line.add(cell.toString());if(!isBlankRow(line))rows.add(line);}
        if(skipHeader&&!rows.isEmpty())rows.remove(0);
        return rows;
    }

    private static boolean isBlankRow(List<String> row) {
        for(String cell:row)if(cell!=null&&!cell.trim().isEmpty())return false;
        return true;
    }

    private static String basename(String filename) {
        String value=filename==null?"":filename.trim();
        int slash=Math.max(value.lastIndexOf('/'),value.lastIndexOf('\\'));
        return slash>=0?value.substring(slash+1):value;
    }

    private static String asciiFallback(String filename) {
        boolean ascii=true;
        for(int i=0;i<filename.length();i++){char c=filename.charAt(i);if(c<0x20||c>0x7e){ascii=false;break;}}
        if(ascii)return filename;
        int dot=filename.lastIndexOf('.');
        String ext=dot>=0&&dot<filename.length()-1?filename.substring(dot):"";
        if(!ext.chars().allMatch(c->c<0x80&&c>=0x20))ext="";
        return "download"+ext;
    }
}

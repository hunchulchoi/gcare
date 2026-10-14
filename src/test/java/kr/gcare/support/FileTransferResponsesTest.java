package kr.gcare.support;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;

public class FileTransferResponsesTest {
    @Test public void attachmentSetsSafeDispositionNoStoreAndBody() throws Exception {
        MockHttpServletResponse response=new MockHttpServletResponse();
        byte[] body="hello".getBytes(StandardCharsets.UTF_8);
        FileTransferResponses.attachment(response,"text/plain","보고서.txt",body);
        assertEquals(200,response.getStatus());
        assertEquals("no-store",response.getHeader("Cache-Control"));
        assertEquals("text/plain;charset=UTF-8",response.getContentType());
        assertEquals(5,response.getContentLength());
        String disposition=response.getHeader("Content-Disposition");
        assertThat(disposition,startsWith("attachment;"));
        assertThat(disposition,containsString("filename=\"download.txt\""));
        assertThat(disposition,containsString("filename*=UTF-8''"));
        assertThat(disposition,containsString("%EB%B3%B4%EA%B3%A0%EC%84%9C.txt"));
        assertThat(disposition,not(containsString("\r")));
        assertThat(disposition,not(containsString("\n")));
        assertArrayEquals(body,response.getContentAsByteArray());
    }

    @Test public void contentDispositionEscapesQuotesAndStripsControlChars() {
        String value=FileTransferResponses.contentDisposition("a\"b\rc\n.xlsx");
        assertThat(value,containsString("attachment;"));
        assertThat(value,not(containsString("\r")));
        assertThat(value,not(containsString("\n")));
        assertThat(value,containsString("filename*=UTF-8''"));
    }

    @Test public void excelCsvWritesBomHeadersEscapedCellsAndCsvMediaType() throws Exception {
        MockHttpServletResponse response=new MockHttpServletResponse();
        List<String> headers=Arrays.asList("이름","비고");
        List<List<String>> rows=Collections.singletonList(Arrays.asList("홍,\"길동\"","줄\n바꿈"));
        FileTransferResponses.excelCsv(response,"통계발췌",headers,rows);
        assertEquals("text/csv;charset=UTF-8",response.getContentType());
        assertThat(response.getHeader("Content-Disposition"),containsString(".csv"));
        byte[] bytes=response.getContentAsByteArray();
        assertEquals((byte)0xEF,bytes[0]);assertEquals((byte)0xBB,bytes[1]);assertEquals((byte)0xBF,bytes[2]);
        String text=new String(bytes,3,bytes.length-3,StandardCharsets.UTF_8);
        assertThat(text,startsWith("\"이름\",\"비고\"\r\n"));
        assertThat(text,containsString("\"홍,\"\"길동\"\"\""));
        assertThat(text,containsString("\"줄\n바꿈\""));
    }

    @Test public void csvCellQuotesSpecialCharacters() {
        assertEquals("\"a\"",FileTransferResponses.csvCell("a"));
        assertEquals("\"a\"\"b\"",FileTransferResponses.csvCell("a\"b"));
        assertEquals("\"a,b\"",FileTransferResponses.csvCell("a,b"));
    }

    @Test public void parseExcelCsvStripsBomSkipsHeaderAndKeepsQuotedCommas() {
        String csv="memberId,categoryCode\r\n\"a,b\",support-a\r\n";
        byte[] bom=new byte[]{(byte)0xEF,(byte)0xBB,(byte)0xBF};
        byte[] payload=csv.getBytes(StandardCharsets.UTF_8);
        byte[] body=new byte[bom.length+payload.length];
        System.arraycopy(bom,0,body,0,bom.length);
        System.arraycopy(payload,0,body,bom.length,payload.length);
        List<List<String>> rows=FileTransferResponses.parseExcelCsv(body,true);
        assertEquals(1,rows.size());
        assertEquals(Arrays.asList("a,b","support-a"),rows.get(0));
    }
}

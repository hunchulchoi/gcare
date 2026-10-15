package kr.gcare.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

import java.io.IOException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import kr.gcare.support.FileTransferResponses;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Runs the production servlet filters so the container-level encoding behaviour is observable. */
public class ResponseEncodingTest {
    private MockMvc mvc;

    @RestController
    static class Endpoints {
        @GetMapping("/image") public void image(HttpServletResponse response) throws IOException {
            FileTransferResponses.attachment(response, "image/png", "thumbnail.png", new byte[] {1, 2, 3});
        }
        @GetMapping("/pdf") public void pdf(HttpServletResponse response) throws IOException {
            FileTransferResponses.attachment(response, "application/pdf", "proof.pdf", new byte[] {1});
        }
        @GetMapping("/csv") public void csv(HttpServletResponse response) throws IOException {
            FileTransferResponses.attachment(response, "text/csv", "export.csv", new byte[] {1});
        }
        @PostMapping("/echo") public String echo(HttpServletRequest request) { return request.getCharacterEncoding(); }
    }

    @Before
    public void setup() {
        mvc = standaloneSetup(new Endpoints()).addFilters(new ApplicationInitializer().getServletFilters()).build();
    }

    @Test
    public void binaryDownloadsKeepTheirExactMediaType() throws Exception {
        for (String path : new String[] {"/image", "/pdf"}) {
            MockHttpServletResponse response = mvc.perform(get(path)).andReturn().getResponse();
            assertEquals(path.equals("/image") ? "image/png" : "application/pdf", response.getContentType());
            // Tomcat appends ";charset=" to any content type once the response encoding was set explicitly,
            // so the filter must not force the response encoding (stage Tomcat showed image/png;charset=UTF-8).
            assertNotEquals(path + " response encoding must not be forced", "UTF-8", response.getCharacterEncoding());
        }
    }

    @Test
    public void textDownloadsStillDeclareUtf8() throws Exception {
        assertEquals("text/csv;charset=UTF-8", mvc.perform(get("/csv")).andReturn().getResponse().getContentType());
    }

    @Test
    public void requestBodiesAreStillDecodedAsUtf8() throws Exception {
        assertEquals("UTF-8", mvc.perform(post("/echo").contentType(MediaType.TEXT_PLAIN).content("한글"))
            .andReturn().getResponse().getContentAsString());
    }
}

package kr.gcare.web;

import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.context.WebApplicationContext;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@RunWith(SpringJUnit4ClassRunner.class)
@WebAppConfiguration
@ContextConfiguration(classes = {WebConfig.class, SecurityConfig.class})
public class FrontendDeliveryTest {
    @Autowired private WebApplicationContext context;
    @Test public void pageUsesPinnedCdnLibrariesAndUnbundledLocalModule() throws Exception {
        webAppContextSetup(context).apply(springSecurity()).build().perform(get("/"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("krds-uiux@1.1.0")))
            .andExpect(content().string(containsString("htmx.org@2.0.11")))
            .andExpect(content().string(containsString("alpinejs@3.17.4")))
            .andExpect(content().string(containsString("sweetalert2@11.26.25")))
            .andExpect(content().string(containsString("type=\"module\"")))
            .andExpect(content().string(not(containsString("/assets/app.css"))));
        webAppContextSetup(context).apply(springSecurity()).build().perform(get("/assets/app.js"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("./ui-feedback.js")))
            .andExpect(content().string(not(containsString("from 'htmx.org'"))));
    }
}

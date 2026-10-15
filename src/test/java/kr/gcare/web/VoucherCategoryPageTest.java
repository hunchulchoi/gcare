package kr.gcare.web;

import java.util.UUID;
import kr.gcare.config.*;
import kr.gcare.security.*;
import kr.gcare.service.*;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.*;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class VoucherCategoryPageTest {
    @Autowired private WebApplicationContext context;
    @Autowired private VoucherCategoryService categories;
    private MockMvc mvc;private String code;
    private final Authentication admin=member("amount-page-admin","Synthetic",MemberRole.ADMIN);
    @Before public void setup(){
        mvc=webAppContextSetup(context).apply(springSecurity()).build();code="page-"+UUID.randomUUID();
        VoucherCategoryInput input=new VoucherCategoryInput();input.name="합성 분류 <literal>";input.expectedRevision=-1L;categories.save(admin,code,input);
    }
    @Test public void administratorGetsKrdsAmountPageAndExistingApiUrl() throws Exception {
        mvc.perform(get("/admin/voucher-categories/"+code+"/amount-rules").with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(view().name("voucher-amount-rules"))
            .andExpect(content().string(containsString("data-voucher-amount-rules")))
            .andExpect(content().string(containsString("/api/admin/voucher-categories/"+code+"/amount-rules")))
            .andExpect(content().string(containsString("합성 분류 &lt;literal&gt;")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(containsString("금액(양의 정수)")))
            .andExpect(content().string(not(containsString("bootstrap"))));
    }
    @Test public void missingCategoryDoesNotRenderWorkingForm() throws Exception {
        mvc.perform(get("/admin/voucher-categories/missing-category/amount-rules").with(authentication(admin)))
            .andExpect(status().isNotFound()).andExpect(content().string(not(containsString("<form data-amount-form"))));
    }
    @Test public void invalidCodeIsRejected() throws Exception {
        mvc.perform(get("/admin/voucher-categories/invalid.code/amount-rules").with(authentication(admin)))
            .andExpect(status().isBadRequest());
    }
    @Test public void otherRolesCannotEnterAmountPage() throws Exception {
        mvc.perform(get("/admin/voucher-categories/"+code+"/amount-rules").with(authentication(member("u","Synthetic",MemberRole.USER))))
            .andExpect(status().isForbidden());
        mvc.perform(get("/admin/voucher-categories/"+code+"/amount-rules"))
            .andExpect(status().is3xxRedirection());
    }
    @Test public void missingPersistenceServiceReturnsUnavailable() throws Exception {
        org.springframework.web.servlet.view.InternalResourceViewResolver views=new org.springframework.web.servlet.view.InternalResourceViewResolver();
        views.setPrefix("/WEB-INF/templates/");views.setSuffix(".html");
        standaloneSetup(new VoucherCategoryPageController(new AccessPolicy())).setViewResolvers(views).build()
            .perform(get("/admin/voucher-categories/"+code+"/amount-rules").principal(admin)).andExpect(status().isServiceUnavailable());
    }
}

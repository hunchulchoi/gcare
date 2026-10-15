package kr.gcare.web;

import java.sql.Timestamp;
import javax.sql.DataSource;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.ConsentService;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class VoucherClaimPageTest {
    private static final String PATH="/user/voucher-claims";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc;private JdbcTemplate jdbc;
    private final Authentication user=member("claim-page-user","Synthetic",MemberRole.USER);
    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms",1,"Test","Synthetic",true,"USER",true,new Timestamp(0));
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);
        jdbc.update("insert into gcare_voucher_eligible_user(member_id,category_code,eligibility_status,approved_at,revision,updated_at) values(?,?,?,current_timestamp,0,current_timestamp)",
            "claim-page-user","support-a","APPROVED");
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    @Test public void eligibleUserGetsClaimableTableClaimFormAndOwnClaimsWithoutInlineCode() throws Exception {
        mvc.perform(get(PATH).with(authentication(user)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control",containsString("no-store"))).andExpect(view().name("voucher-claims"))
            .andExpect(content().string(containsString("<section data-voucher-claims")))
            .andExpect(content().string(containsString("data-claimable-url=\"/api/user/voucher-claims/claimable\"")))
            .andExpect(content().string(containsString("data-claims-url=\"/api/user/voucher-claims\"")))
            .andExpect(content().string(containsString("data-account-url=\"/user/voucher-account\"")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(containsString("name=\"note\"")))
            .andExpect(content().string(containsString("name=\"visibility\"")))
            .andExpect(content().string(containsString("data-claim-submit")))
            .andExpect(content().string(containsString("data-claim-cancel-help")))
            .andExpect(content().string(containsString("href=\"/user/voucher-account\"")))
            .andExpect(content().string(not(containsString("hx-confirm")))).andExpect(content().string(not(containsString("alert("))))
            .andExpect(content().string(not(containsString("confirm(")))).andExpect(content().string(not(containsString("bootstrap"))))
            .andExpect(content().string(not(containsString("style="))));
    }
    @Test public void pageRejectsAnonymousOtherRolesForgedUserAndNonEligibleUser() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(get(PATH).header("HX-Request","true")).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.CAREGIVER,MemberRole.ADMIN})
            mvc.perform(get(PATH).with(authentication(member("claim-page-user","Synthetic",role)))).andExpect(status().isForbidden());
        mvc.perform(get(PATH).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("forged").roles("USER"))).andExpect(status().isForbidden());
        jdbc.update("update gcare_voucher_eligible_user set eligibility_status='DELETED',deleted_at=current_timestamp");
        mvc.perform(get(PATH).with(authentication(user))).andExpect(status().isForbidden()).andExpect(header().string("Cache-Control",containsString("no-store")))
            .andExpect(content().string(containsString("바우처 지원 대상자")))
            .andExpect(content().string(not(containsString("<section data-voucher-claims"))));
    }
    @Test public void missingRequiredConsentDoesNotRenderWorkingTable() throws Exception {
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get(PATH).with(authentication(user))).andExpect(status().isForbidden())
            .andExpect(content().string(not(containsString("<section data-voucher-claims"))));
    }
    @Test public void userMenuAndSitemapLinkToClaimsAndAccount() throws Exception {
        for(String path:new String[]{"/user","/sitemap"})
            mvc.perform(get(path).with(authentication(user))).andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/user/voucher-claims\""))).andExpect(content().string(containsString("href=\"/user/voucher-account\"")));
    }
}

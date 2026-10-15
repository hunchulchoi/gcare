package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.ConsentService;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.*;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class VoucherAccountPageTest {
    @Autowired private WebApplicationContext context; @Autowired private DataSource dataSource; @Autowired private ConsentService consents;
    private MockMvc mvc; private JdbcTemplate jdbc;
    private final Authentication user=member("page-account-user","Synthetic",MemberRole.USER);

    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        for(String code:new String[]{"terms","voucher-account"})
            jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
                code,1,"Test","Synthetic","terms".equals(code),"USER",true,new Timestamp(0));
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);
        consents.changeOwn(user,"voucher-account",1,ConsentState.AGREED,-1L);
        Map<String,Object> policy=new HashMap<>();policy.put("gcare.consent.voucher-account-item-code","voucher-account");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("voucher-account-page-policy",policy));
        jdbc.update("insert into gcare_voucher_eligible_user(member_id,category_code,eligibility_status,approved_at,revision,updated_at) values(?,?,?,current_timestamp,0,current_timestamp)","page-account-user","support-a","APPROVED");
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test public void eligibleUserGetsSafeAccountPage() throws Exception {
        mvc.perform(get("/user/voucher-account").with(authentication(user))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(view().name("voucher-account"))
            .andExpect(content().string(containsString("<section data-voucher-account")))
            .andExpect(content().string(containsString("data-api-url=\"/api/user/voucher-account\"")))
            .andExpect(content().string(containsString("name=\"accountNumber\"")))
            .andExpect(content().string(containsString("autocomplete=\"off\"")))
            .andExpect(content().string(not(containsString("hx-confirm")))).andExpect(content().string(not(containsString("alert("))))
            .andExpect(content().string(not(containsString("bootstrap")))).andExpect(content().string(not(containsString("onclick"))));
    }
    @Test public void nonEligibleUserOtherRolesAndAnonymousAreBlocked() throws Exception {
        mvc.perform(get("/user/voucher-account").with(authentication(member("page-other","Synthetic",MemberRole.USER)))).andExpect(status().isForbidden())
            .andExpect(content().string(containsString("승인된 이용자만"))).andExpect(content().string(not(containsString("data-voucher-account"))));
        mvc.perform(get("/user/voucher-account").with(authentication(member("page-cg","Synthetic",MemberRole.CAREGIVER)))).andExpect(status().isForbidden());
        mvc.perform(get("/user/voucher-account")).andExpect(status().is3xxRedirection());
    }
    @Test public void adminPageIsAdminOnly() throws Exception {
        mvc.perform(get("/admin/voucher-accounts").with(authentication(member("page-admin","Synthetic",MemberRole.ADMIN)))).andExpect(status().isOk())
            .andExpect(view().name("admin-voucher-accounts")).andExpect(content().string(containsString("<section data-admin-voucher-accounts")))
            .andExpect(content().string(containsString("data-api-url=\"/api/admin/voucher-accounts\"")));
        mvc.perform(get("/admin/voucher-accounts").with(authentication(user))).andExpect(status().isForbidden());
    }
}

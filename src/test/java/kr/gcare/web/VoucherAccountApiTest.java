package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.ConsentService;
import kr.gcare.service.VoucherAccountService;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.*;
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
import static org.junit.Assert.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class VoucherAccountApiTest {
    @Autowired private WebApplicationContext context; @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents; @Autowired private VoucherAccountService accounts;
    private MockMvc mvc; private JdbcTemplate jdbc; private final ObjectMapper json=new ObjectMapper();
    private Map<String,Object> policy;
    private final Authentication user=member("account-user","Test",MemberRole.USER);
    private final Authentication admin=member("account-admin","Test",MemberRole.ADMIN);
    private final String path="/api/user/voucher-account";

    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        document("terms",true);document("voucher-account",false);
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);
        consents.changeOwn(user,"voucher-account",1,ConsentState.AGREED,-1L);
        policy=new HashMap<>();policy.put("gcare.consent.voucher-account-item-code","voucher-account");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("voucher-account-policy",policy));
        eligible("account-user");
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    private void document(String code,boolean required) {
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            code,1,"Test","Synthetic",required,"USER",true,new Timestamp(0));
    }
    private void eligible(String memberId) {
        jdbc.update("insert into gcare_voucher_eligible_user(member_id,category_code,eligibility_status,approved_at,revision,updated_at) values(?,?,?,current_timestamp,0,current_timestamp)",
            memberId,"support-a","APPROVED");
    }
    private String body(String bank,String number,String holder,long revision) throws Exception {
        Map<String,Object> value=new LinkedHashMap<>();value.put("bankCode",bank);value.put("accountNumber",number);value.put("holderName",holder);value.put("expectedRevision",revision);
        return json.writeValueAsString(value);
    }
    private org.springframework.test.web.servlet.ResultActions save(Authentication who,String body) throws Exception {
        return mvc.perform(put(path).with(authentication(who)).with(csrf()).contentType("application/json").content(body));
    }
    private JsonNode saved(String number) throws Exception {
        return json.readTree(save(user,body("004",number,"홍길동",-1)).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }

    @Test public void eligibleUserRegistersAccountAndSeesOnlyMaskedValuesEncryptedAtRest() throws Exception {
        JsonNode value=saved("110-123-456789");
        assertEquals("004",value.get("account").get("bankCode").asText());
        assertEquals("********6789",value.get("account").get("maskedAccountNumber").asText());
        assertEquals("홍*동",value.get("account").get("maskedHolderName").asText());
        assertEquals(1,value.get("account").get("versionNo").asInt());
        assertEquals(0,value.get("revision").asInt());
        assertFalse(value.toString().contains("110123456789"));
        String stored=new String(jdbc.queryForObject("select account_number_enc from gcare_voucher_account_version",byte[].class),java.nio.charset.StandardCharsets.ISO_8859_1);
        assertFalse(stored.contains("110123456789"));
        mvc.perform(get(path).with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(not(containsString("110123456789")))).andExpect(jp("$.account.proof").value(null));
    }
    @Test public void updateAppendsVersionAndMovesCurrentPointerWhileReplayIsIdempotent() throws Exception {
        saved("110123456789");
        save(user,body("004","110123456789","홍길동",-1)).andExpect(status().isOk());
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_voucher_account_version",Integer.class).intValue());
        JsonNode next=json.readTree(save(user,body("088","123456780000","홍길동",0)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(2,next.get("account").get("versionNo").asInt());assertEquals(1,next.get("revision").asInt());
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_voucher_account_version",Integer.class).intValue());
        save(user,body("088","123456780000","홍길동",0)).andExpect(status().isOk()).andExpect(jp("$.account.versionNo").value(2));
        save(user,body("011","123456781111","홍길동",0)).andExpect(status().isConflict());
        assertEquals(accountVersionId(),accounts.currentVersionId("account-user"));
        assertNull(accounts.currentVersionId("nobody"));
    }
    private Json jp(String path){return new Json(path);}
    private final class Json implements org.springframework.test.web.servlet.ResultMatcher {
        private final String path;private Object expected;
        Json(String path){this.path=path.substring(2);}
        Json value(Object expected){this.expected=expected;return this;}
        public void match(org.springframework.test.web.servlet.MvcResult result) throws Exception {
            JsonNode node=json.readTree(result.getResponse().getContentAsString());
            for(String part:path.split("\\."))node=node==null?null:node.get(part);
            if(expected==null)assertTrue(node==null||node.isNull());else assertEquals(expected.toString(),node.asText());
        }
    }
    private String accountVersionId(){return jdbc.queryForObject("select current_version_id from gcare_voucher_account where member_id='account-user'",String.class);}
    @Test public void invalidFormatsAreRejected() throws Exception {
        save(user,body("!","110123456789","홍길동",-1)).andExpect(status().isBadRequest()).andExpect(jp("$.code").value("INVALID_VOUCHER_BANK_CODE"));
        save(user,body("004","12ab","홍길동",-1)).andExpect(status().isBadRequest()).andExpect(jp("$.code").value("INVALID_VOUCHER_ACCOUNT_NUMBER"));
        save(user,body("004","110123456789","",-1)).andExpect(status().isBadRequest()).andExpect(jp("$.code").value("INVALID_VOUCHER_HOLDER_NAME"));
        save(user,body("004","110123456789","<b>x</b>",-1)).andExpect(status().isBadRequest());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_voucher_account_version",Integer.class).intValue());
    }
    @Test public void nonEligibleOrExpiredUsersAreForbiddenAndOthersCannotTouch() throws Exception {
        Authentication other=member("not-eligible","Test",MemberRole.USER);
        save(other,body("004","110123456789","홍길동",-1)).andExpect(status().isForbidden()).andExpect(jp("$.code").value("VOUCHER_ACCOUNT_NOT_ELIGIBLE"));
        mvc.perform(get(path).with(authentication(other))).andExpect(status().isForbidden());
        jdbc.update("update gcare_voucher_eligible_user set valid_to=date '2000-01-01' where member_id='account-user'");
        save(user,body("004","110123456789","홍길동",-1)).andExpect(status().isForbidden());
        Authentication caregiver=member("account-caregiver","Test",MemberRole.CAREGIVER);
        mvc.perform(get(path).with(authentication(caregiver))).andExpect(status().isForbidden());
        mvc.perform(put(path).with(authentication(user)).contentType("application/json").content(body("004","110123456789","홍길동",-1))).andExpect(status().isForbidden());
    }
    @Test public void accountConsentIsRequiredAndMissingPolicyIs503() throws Exception {
        consents.changeOwn(user,"voucher-account",1,ConsentState.WITHDRAWN,0L);
        save(user,body("004","110123456789","홍길동",-1)).andExpect(status().isForbidden()).andExpect(jp("$.code").value("VOUCHER_ACCOUNT_CONSENT_REQUIRED"));
        policy.put("gcare.consent.voucher-account-item-code","");
        save(user,body("004","110123456789","홍길동",-1)).andExpect(status().isServiceUnavailable());
        policy.put("gcare.consent.voucher-account-item-code","voucher-account");
        consents.changeOwn(user,"voucher-account",1,ConsentState.AGREED,1L);
        saved("110123456789");
    }
    @Test public void adminReadsMaskedDetailOnlyAndOthersCannot() throws Exception {
        saved("110123456789");
        mvc.perform(get("/api/admin/voucher-accounts/account-user").with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(jp("$.account.maskedAccountNumber").value("********6789"))
            .andExpect(content().string(not(containsString("110123456789"))));
        mvc.perform(get("/api/admin/voucher-accounts/account-user").with(authentication(user))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/voucher-accounts/nobody").with(authentication(admin))).andExpect(status().isNotFound());
    }
}

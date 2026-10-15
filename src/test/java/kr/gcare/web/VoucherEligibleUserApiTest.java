package kr.gcare.web;

import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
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
public class VoucherEligibleUserApiTest {
    @Autowired private WebApplicationContext context; @Autowired private DataSource dataSource;
    private MockMvc mvc; private JdbcTemplate jdbc; private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("eligible-admin","Test",MemberRole.ADMIN);
    private final String root="/api/admin/voucher-eligible-users";

    @Before public void setup() {
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
        jdbc=new JdbcTemplate(dataSource);
        jdbc.update("insert into gcare_voucher_category(category_code,name,revision,updated_at) values(?,?,?,current_timestamp)",
            "support-a","합성 분류",0L);
    }

    private String body(String memberId,String categoryCode) throws Exception {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("memberId",memberId);value.put("categoryCode",categoryCode);
        return json.writeValueAsString(value);
    }

    private JsonNode create(String memberId,String categoryCode,int status) throws Exception {
        return json.readTree(mvc.perform(post(root).with(authentication(admin)).with(csrf())
            .contentType("application/json").content(body(memberId,categoryCode)))
            .andExpect(status().is(status)).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString());
    }

    @Test public void registersEligibleUserWithAdminCsrfAndBlocksDuplicate() throws Exception {
        JsonNode first=create("user-one","support-a",201);
        assertEquals("user-one",first.get("memberId").asText());
        assertEquals("support-a",first.get("categoryCode").asText());
        assertEquals("APPROVED",first.get("eligibilityStatus").asText());
        assertTrue(first.get("approvedAt").asLong()>0);
        create("user-one","support-a",409);
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_voucher_eligible_user",Integer.class).intValue());
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_voucher_eligible_event",Integer.class).intValue());
    }

    @Test public void listsEligibleUsersForAdminWithPagingAndBlocksOtherRoles() throws Exception {
        create("list-b","support-a",201);
        create("list-a","support-a",201);
        JsonNode listed=json.readTree(mvc.perform(get(root).param("sort","memberId,asc").param("page","0").param("size","20")
            .with(authentication(admin)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString());
        assertEquals(2,listed.get("total").asInt());
        assertEquals(2,listed.get("items").size());
        assertEquals("list-a",listed.get("items").get(0).get("memberId").asText());
        assertEquals("APPROVED",listed.get("items").get(0).get("eligibilityStatus").asText());
        JsonNode filtered=json.readTree(mvc.perform(get(root).param("q","list-b").with(authentication(admin)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1,filtered.get("total").asInt());
        assertEquals("list-b",filtered.get("items").get(0).get("memberId").asText());
        mvc.perform(get(root)).andExpect(status().isUnauthorized());
        mvc.perform(get(root).with(authentication(member("u","Test",MemberRole.USER))))
            .andExpect(status().isForbidden());
    }

    @Test public void boundaryRolesCsrfAndInvalidInputDoNotCreateRows() throws Exception {
        mvc.perform(post(root).with(csrf()).contentType("application/json").content(body("u","support-a")))
            .andExpect(status().isUnauthorized()).andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(post(root).with(authentication(member("u","Test",MemberRole.USER))).with(csrf())
            .contentType("application/json").content(body("u","support-a")))
            .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
        mvc.perform(post(root).with(authentication(admin)).contentType("application/json").content(body("u","support-a")))
            .andExpect(status().isForbidden());
        create("","support-a",400);
        create("bad member","support-a",400);
        create("user-two","missing",404);
        create("user-two","bad.code",400);
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_voucher_eligible_user",Integer.class).intValue());
    }

    @Test public void csvUploadAcceptsBomRowsAndReportsPerRowErrors() throws Exception {
        create("kept-user","support-a",201);
        String csv="memberId,categoryCode\r\n"
            +"ok-user,support-a\r\n"
            +",support-a\r\n"
            +"kept-user,support-a\r\n"
            +"bad member,support-a\r\n"
            +"ghost,missing\r\n";
        byte[] bom=new byte[]{(byte)0xEF,(byte)0xBB,(byte)0xBF};
        byte[] payload=csv.getBytes(StandardCharsets.UTF_8);
        byte[] file=new byte[bom.length+payload.length];
        System.arraycopy(bom,0,file,0,bom.length);
        System.arraycopy(payload,0,file,bom.length,payload.length);
        JsonNode result=json.readTree(mvc.perform(fileUpload(root+"/uploads")
            .file(new MockMultipartFile("file","list.csv","text/csv",file))
            .with(authentication(admin)).with(csrf()))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString());
        assertEquals(1,result.get("accepted").asInt());
        assertEquals(4,result.get("rejected").asInt());
        assertEquals(4,result.get("errors").size());
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_voucher_eligible_user",Integer.class).intValue());
        Set<String> codes=new HashSet<>();
        for(JsonNode error:result.get("errors")) codes.add(error.get("code").asText());
        assertTrue(codes.contains("REQUIRED_ELIGIBLE_FIELD"));
        assertTrue(codes.contains("DUPLICATE_ELIGIBLE_USER"));
        assertTrue(codes.contains("INVALID_ELIGIBLE_MEMBER_ID"));
        assertTrue(codes.contains("VOUCHER_CATEGORY_NOT_FOUND"));
    }

    @Test public void csvUploadRejectsAnonymousUserAndOversizedBody() throws Exception {
        byte[] tiny="memberId,categoryCode\r\nok,support-a\r\n".getBytes(StandardCharsets.UTF_8);
        mvc.perform(fileUpload(root+"/uploads").file(new MockMultipartFile("file","list.csv","text/csv",tiny)).with(csrf()))
            .andExpect(status().isUnauthorized()).andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(fileUpload(root+"/uploads").file(new MockMultipartFile("file","list.csv","text/csv",tiny))
            .with(authentication(member("u","Test",MemberRole.USER))).with(csrf()))
            .andExpect(status().isForbidden());
        byte[] large=new byte[262145];
        Arrays.fill(large,(byte)'a');
        mvc.perform(fileUpload(root+"/uploads").file(new MockMultipartFile("file","list.csv","text/csv",large))
            .with(authentication(admin)).with(csrf()))
            .andExpect(status().isPayloadTooLarge());
    }
}

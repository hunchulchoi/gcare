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
        assertTrue(listed.get("items").get(0).has("categoryName"));
        JsonNode filtered=json.readTree(mvc.perform(get(root).param("q","list-b").with(authentication(admin)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1,filtered.get("total").asInt());
        assertEquals("list-b",filtered.get("items").get(0).get("memberId").asText());
        mvc.perform(get(root)).andExpect(status().isUnauthorized());
        mvc.perform(get(root).with(authentication(member("u","Test",MemberRole.USER))))
            .andExpect(status().isForbidden());
    }

    @Test public void listRowsCarryTheMemberDisplayName() throws Exception {
        create("name-a","support-a",201);create("name-b","support-a",201);
        jdbc.update("insert into gcare_local_account (login_id,member_id,display_name,password_hash,enabled,created_at,updated_at) values(?,?,?,?,?,?,?)","login-name-a","name-a","홍길동","x",true,new java.sql.Timestamp(1000),new java.sql.Timestamp(1000));
        jdbc.update("insert into gcare_local_account_role (login_id,member_role) values(?,?)","login-name-a","USER");
        JsonNode listed=json.readTree(mvc.perform(get(root).param("sort","memberId,asc").with(authentication(admin))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("홍길동",listed.get("items").get(0).get("memberName").asText());assertTrue(listed.get("items").get(1).get("memberName").isNull());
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

    @Autowired private kr.gcare.service.VoucherEligibleUserService service;

    private String update(Long revision,String categoryCode,String validFrom,String validTo) throws Exception {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("expectedRevision",revision);value.put("categoryCode",categoryCode);
        value.put("validFrom",validFrom);value.put("validTo",validTo);
        return json.writeValueAsString(value);
    }

    private JsonNode putJson(String memberId,String body,int status) throws Exception {
        return json.readTree(mvc.perform(put(root+"/"+memberId).with(authentication(admin)).with(csrf())
            .contentType("application/json").content(body))
            .andExpect(status().is(status)).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString());
    }

    private void remove(String memberId,String ifMatch,int status) throws Exception {
        mvc.perform(delete(root+"/"+memberId).with(authentication(admin)).with(csrf()).header("If-Match",ifMatch))
            .andExpect(status().is(status));
    }

    private void addCategory(String code) {
        jdbc.update("insert into gcare_voucher_category(category_code,name,revision,updated_at) values(?,?,?,current_timestamp)",code,"합성 분류 "+code,0L);
    }

    private JsonNode createWithValidity(String memberId,String from,String to) throws Exception {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("memberId",memberId);value.put("categoryCode","support-a");value.put("validFrom",from);value.put("validTo",to);
        return json.readTree(mvc.perform(post(root).with(authentication(admin)).with(csrf()).contentType("application/json")
            .content(json.writeValueAsString(value))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode list(String name,String value) throws Exception {
        return json.readTree(mvc.perform(get(root).param(name,value).with(authentication(admin))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
    }

    @Test public void updateChangesCategoryAndValidityWithRevisionAndEventBeforeAfter() throws Exception {
        addCategory("support-b");
        JsonNode created=create("upd-user","support-a",201);
        assertEquals(0,created.get("revision").asLong());
        assertTrue(created.get("validFrom").isNull());
        JsonNode updated=putJson("upd-user",update(0L,"support-b","2026-01-01","2026-12-31"),200);
        assertEquals("support-b",updated.get("categoryCode").asText());
        assertEquals("2026-01-01",updated.get("validFrom").asText());
        assertEquals("2026-12-31",updated.get("validTo").asText());
        assertEquals(1,updated.get("revision").asLong());
        Map<String,Object> event=jdbc.queryForMap("select * from gcare_voucher_eligible_event where event_action='UPDATE'");
        assertEquals("eligible-admin",event.get("ACTOR_MEMBER_ID"));
        assertEquals("support-a",event.get("BEFORE_CATEGORY_CODE"));
        assertEquals("support-b",event.get("CATEGORY_CODE"));
        assertNull(event.get("BEFORE_VALID_FROM"));
        assertNotNull(event.get("VALID_FROM"));
        mvc.perform(get(root+"/upd-user").with(authentication(admin))).andExpect(status().isOk()).andExpect(header().string("ETag","\"1\""));
    }

    @Test public void updateRejectsStaleRevisionBadInputMissingUserAndBoundaries() throws Exception {
        addCategory("support-b");
        create("upd-two","support-a",201);
        putJson("upd-two",update(0L,"support-b",null,null),200);
        putJson("upd-two",update(0L,"support-a",null,null),409);
        putJson("upd-two",update(1L,"missing",null,null),404);
        putJson("upd-two",update(1L,"support-a","2026-13-01",null),400);
        putJson("upd-two",update(1L,"support-a","2026-05-02","2026-05-01"),400);
        putJson("upd-two",update(null,"support-a",null,null),400);
        putJson("nobody",update(0L,"support-a",null,null),404);
        assertEquals("support-b",jdbc.queryForObject("select category_code from gcare_voucher_eligible_user where member_id='upd-two'",String.class));
        mvc.perform(put(root+"/upd-two").with(csrf()).contentType("application/json").content(update(1L,"support-a",null,null)))
            .andExpect(status().isUnauthorized());
        mvc.perform(put(root+"/upd-two").with(authentication(member("u","Test",MemberRole.USER))).with(csrf())
            .contentType("application/json").content(update(1L,"support-a",null,null))).andExpect(status().isForbidden());
        mvc.perform(put(root+"/upd-two").with(authentication(admin)).contentType("application/json").content(update(1L,"support-a",null,null)))
            .andExpect(status().isForbidden());
    }

    @Test public void updateWithUnchangedValuesIsIdempotentAndWritesNoEvent() throws Exception {
        create("upd-same","support-a",201);
        putJson("upd-same",update(0L,"support-a",null,null),200);
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_voucher_eligible_event where member_id='upd-same'",Integer.class).intValue());
    }

    @Test public void deleteArchivesRowKeepsHistoryAndHidesFromDefaultList() throws Exception {
        create("del-user","support-a",201);
        remove("del-user","\"0\"",204);
        assertEquals("DELETED",jdbc.queryForObject("select eligibility_status from gcare_voucher_eligible_user where member_id='del-user'",String.class));
        Map<String,Object> event=jdbc.queryForMap("select * from gcare_voucher_eligible_event where event_action='DELETE'");
        assertEquals("APPROVED",event.get("BEFORE_STATUS"));
        assertEquals("DELETED",event.get("ELIGIBILITY_STATUS"));
        assertEquals("eligible-admin",event.get("ACTOR_MEMBER_ID"));
        JsonNode active=json.readTree(mvc.perform(get(root).with(authentication(admin))).andReturn().getResponse().getContentAsString());
        assertEquals(0,active.get("total").asInt());
        JsonNode deleted=list("status","DELETED");
        assertEquals(1,deleted.get("total").asInt());
        assertEquals("DELETED",deleted.get("items").get(0).get("eligibilityStatus").asText());
        remove("del-user","\"0\"",204);
        remove("del-user","\"5\"",412);
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_voucher_eligible_event where event_action='DELETE'",Integer.class).intValue());
        putJson("del-user",update(1L,"support-a",null,null),409);
        assertFalse(service.isEligible("del-user",java.time.LocalDate.now()));
    }

    @Test public void deleteChecksRevisionHeaderAndRolesAndReRegistrationReactivates() throws Exception {
        create("del-two","support-a",201);
        remove("del-two","\"9\"",412);
        remove("del-two","bad",400);
        mvc.perform(delete(root+"/del-two").with(authentication(admin)).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(delete(root+"/del-two").with(csrf()).header("If-Match","\"0\"")).andExpect(status().isUnauthorized());
        mvc.perform(delete(root+"/del-two").with(authentication(member("u","Test",MemberRole.USER))).with(csrf()).header("If-Match","\"0\""))
            .andExpect(status().isForbidden());
        remove("nobody","\"0\"",404);
        remove("del-two","\"0\"",204);
        JsonNode again=create("del-two","support-a",201);
        assertEquals("APPROVED",again.get("eligibilityStatus").asText());
        assertTrue(service.isEligible("del-two",java.time.LocalDate.now()));
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_voucher_eligible_user",Integer.class).intValue());
    }

    @Test public void registerAcceptsValidityAndListFiltersByValidOn() throws Exception {
        JsonNode created=createWithValidity("val-user","2026-03-01","2026-03-31");
        assertEquals("2026-03-01",created.get("validFrom").asText());
        assertEquals("2026-03-31",created.get("validTo").asText());
        create("open-user","support-a",201);
        String[][] cases={{"2026-02-28","1"},{"2026-03-01","2"},{"2026-03-31","2"},{"2026-04-01","1"}};
        for(String[] c:cases) assertEquals(c[0],Integer.parseInt(c[1]),list("validOn",c[0]).get("total").asInt());
        mvc.perform(get(root).param("validOn","nope").with(authentication(admin))).andExpect(status().isBadRequest());
    }

    @Test public void isEligibleRespectsInclusiveValidityAndMissingUsers() throws Exception {
        createWithValidity("gate-user","2026-03-01","2026-03-31");
        create("gate-open","support-a",201);
        assertFalse(service.isEligible("gate-user",java.time.LocalDate.of(2026,2,28)));
        assertTrue(service.isEligible("gate-user",java.time.LocalDate.of(2026,3,1)));
        assertTrue(service.isEligible("gate-user",java.time.LocalDate.of(2026,3,31)));
        assertFalse(service.isEligible("gate-user",java.time.LocalDate.of(2026,4,1)));
        assertTrue(service.isEligible("gate-open",java.time.LocalDate.of(2099,1,1)));
        assertFalse(service.isEligible("ghost",java.time.LocalDate.of(2026,3,1)));
        assertFalse(service.isEligible(null,java.time.LocalDate.of(2026,3,1)));
        assertFalse(service.isEligible("gate-open",null));
    }

    @Test public void uploadIsSingleTransactionAndDatabaseErrorRollsBackAcceptedRows() throws Exception {
        jdbc.execute("alter table gcare_voucher_eligible_user add constraint chk_no_boom check (member_id <> 'boom-row')");
        byte[] csv="memberId,categoryCode\r\nok-one,support-a\r\nok-two,support-a\r\nboom-row,support-a\r\n".getBytes(StandardCharsets.UTF_8);
        mvc.perform(fileUpload(root+"/uploads").file(new MockMultipartFile("file","list.csv","text/csv",csv))
            .with(authentication(admin)).with(csrf())).andExpect(status().isConflict());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_voucher_eligible_user",Integer.class).intValue());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_voucher_eligible_event",Integer.class).intValue());
    }
}

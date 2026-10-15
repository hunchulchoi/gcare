package kr.gcare.web;

import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.ConsentService;
import kr.gcare.support.PersistenceTestConfig;
import kr.gcare.support.TestImages;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.*;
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
public class VoucherAccountProofApiTest {
    @Autowired private WebApplicationContext context; @Autowired private DataSource dataSource; @Autowired private ConsentService consents;
    private MockMvc mvc; private JdbcTemplate jdbc; private final ObjectMapper json=new ObjectMapper(); private Map<String,Object> policy;
    private final Authentication user=member("proof-user","Test",MemberRole.USER);
    private final Authentication admin=member("proof-admin","Test",MemberRole.ADMIN);
    private final String base="/api/user/voucher-account";

    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);
        document("terms",true);document("voucher-account",false);
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);consents.changeOwn(user,"voucher-account",1,ConsentState.AGREED,-1L);
        policy=new HashMap<>();policy.put("gcare.consent.voucher-account-item-code","voucher-account");policy.put("gcare.credential.storage-mode","JPA_BLOB");
        policy.put("gcare.credential.allowed-formats","PDF,PNG,JPEG");policy.put("gcare.credential.max-bytes","1048576");policy.put("gcare.credential.image-max-pixels","1000000");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("voucher-proof-policy",policy));
        jdbc.update("insert into gcare_voucher_eligible_user(member_id,category_code,eligibility_status,approved_at,revision,updated_at) values(?,?,?,current_timestamp,0,current_timestamp)","proof-user","support-a","APPROVED");
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    private void document(String code,boolean required) {
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            code,1,"Test","Synthetic",required,"USER",true,new Timestamp(0));
    }
    private void account() throws Exception {
        mvc.perform(put(base).with(authentication(user)).with(csrf()).contentType("application/json")
            .content("{\"bankCode\":\"004\",\"accountNumber\":\"110123456789\",\"holderName\":\"홍길동\",\"expectedRevision\":-1}")).andExpect(status().isOk());
    }
    private org.springframework.test.web.servlet.ResultActions send(Authentication who,String name,String type,byte[] body) throws Exception {
        return mvc.perform(fileUpload(base+"/proofs").file(new MockMultipartFile("file",name,type,body)).with(authentication(who)).with(csrf()));
    }
    private String upload(String name,String type,byte[] body) throws Exception {
        return json.readTree(send(user,name,type,body).andExpect(status().isCreated()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(not(containsString(name)))).andReturn().getResponse().getContentAsString()).get("proofId").asText();
    }
    private byte[] png() { return TestImages.bytes("png",640,480); }
    private byte[] pdf() { return "%PDF-1.7\nsynthetic\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII); }
    private void inspect(String id,String reply,int expected) throws Exception {
        try(java.net.ServerSocket server=new java.net.ServerSocket(0,1,java.net.InetAddress.getByName("127.0.0.1"))){
            java.util.concurrent.ExecutorService executor=java.util.concurrent.Executors.newSingleThreadExecutor();
            executor.submit(()->{try(java.net.Socket socket=server.accept()){
                java.io.DataInputStream input=new java.io.DataInputStream(socket.getInputStream());byte[] command=new byte[10];input.readFully(command);
                int count;while((count=input.readInt())!=0){ input.readFully(new byte[count]); }
                socket.getOutputStream().write(reply.getBytes("US-ASCII"));return null;}});
            policy.put("gcare.credential.scanner.provider","CLAMAV");policy.put("gcare.credential.scanner.host","127.0.0.1");
            policy.put("gcare.credential.scanner.port",String.valueOf(server.getLocalPort()));policy.put("gcare.credential.scanner.transport","LOOPBACK_TCP");
            policy.put("gcare.credential.scanner.timeout-ms","1000");
            try { mvc.perform(post(base+"/proofs/"+id+"/inspection").with(authentication(user)).with(csrf())).andExpect(status().is(expected)); }
            finally { executor.shutdownNow(); }
        }
    }
    private String scan(String id){return jdbc.queryForObject("select scan_status from gcare_voucher_account_proof where proof_id=?",String.class,id);}

    @Test public void proofNeedsAccountAndIsStoredEncryptedInQuarantineWithIdempotentReplay() throws Exception {
        send(user,"bank.png","image/png",png()).andExpect(status().isConflict());
        account();
        String id=upload("bank.png","image/png",png());
        assertEquals(id,upload("bank.png","image/png",png()));
        assertEquals("QUARANTINED",scan(id));
        assertEquals(1,jdbc.queryForObject("select count(*) from gcare_voucher_account_proof",Integer.class).intValue());
        byte[] stored=jdbc.queryForObject("select content_enc from gcare_voucher_account_proof where proof_id=?",byte[].class,id);
        assertFalse(Arrays.equals(png(),stored));
        mvc.perform(get(base).with(authentication(user))).andExpect(status().isOk()).andExpect(content().string(containsString("QUARANTINED")))
            .andExpect(content().string(containsString("\"proofReady\":false")));
        mvc.perform(get(base+"/proofs/"+id+"/content").with(authentication(user))).andExpect(status().isLocked());
    }
    @Test public void invalidFilesCsrfAndNonEligibleAreRejected() throws Exception {
        account();
        send(user,"bank.pdf","application/pdf","not a pdf".getBytes()).andExpect(status().isBadRequest());
        send(user,"bank.exe","application/octet-stream",png()).andExpect(status().isBadRequest());
        mvc.perform(fileUpload(base+"/proofs").file(new MockMultipartFile("file","bank.png","image/png",png())).with(authentication(user))).andExpect(status().isForbidden());
        send(member("someone","Test",MemberRole.USER),"bank.png","image/png",png()).andExpect(status().isForbidden());
        policy.put("gcare.credential.storage-mode","");
        send(user,"bank.png","image/png",png()).andExpect(status().isServiceUnavailable());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_voucher_account_proof",Integer.class).intValue());
    }
    @Test public void cleanImageGetsDerivativesAndOnlyOwnerAndAdminCanDownload() throws Exception {
        account();String id=upload("bank.png","image/png",png());
        inspect(id,"stream: OK\0",200);
        assertEquals("CLEAN",scan(id));
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_image_derivative where owner_kind='VOUCHER_PROOF' and owner_ref=?",Integer.class,id).intValue());
        byte[] original=mvc.perform(get(base+"/proofs/"+id+"/content").with(authentication(user))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control",containsString("no-store"))).andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(png(),original);
        byte[] thumb=mvc.perform(get(base+"/proofs/"+id+"/content").param("variant","thumbnail").with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertTrue(thumb.length>0&&!Arrays.equals(original,thumb));
        mvc.perform(get(base+"/proofs/"+id+"/content").param("variant","huge").with(authentication(user))).andExpect(status().isBadRequest());
        String adminUri="/api/admin/voucher-accounts/proof-user/proofs/"+id+"/content";
        mvc.perform(get(adminUri).with(authentication(admin))).andExpect(status().isOk());
        mvc.perform(get(adminUri).param("variant","display").with(authentication(admin))).andExpect(status().isOk());
        mvc.perform(get(adminUri).with(authentication(user))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/voucher-accounts/other-member/proofs/"+id+"/content").with(authentication(admin))).andExpect(status().isNotFound());
        Authentication other=member("proof-other","Test",MemberRole.USER);
        mvc.perform(get(base+"/proofs/"+id+"/content").with(authentication(other))).andExpect(status().isForbidden());
        mvc.perform(get(base).with(authentication(user))).andExpect(content().string(containsString("\"proofReady\":true")));
        mvc.perform(get("/api/admin/voucher-accounts/proof-user").with(authentication(admin))).andExpect(content().string(containsString("CLEAN")));
    }
    @Test public void foreignEligibleUserCannotReadAnotherMembersProof() throws Exception {
        account();String id=upload("bank.png","image/png",png());inspect(id,"stream: OK\0",200);
        Authentication other=member("proof-other","Test",MemberRole.USER);
        jdbc.update("insert into gcare_voucher_eligible_user(member_id,category_code,eligibility_status,approved_at,revision,updated_at) values(?,?,?,current_timestamp,0,current_timestamp)","proof-other","support-a","APPROVED");
        consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);consents.changeOwn(other,"voucher-account",1,ConsentState.AGREED,-1L);
        mvc.perform(get(base+"/proofs/"+id+"/content").with(authentication(other))).andExpect(status().isNotFound());
        mvc.perform(post(base+"/proofs/"+id+"/inspection").with(authentication(other)).with(csrf())).andExpect(status().isNotFound());
    }
    @Test public void malwareRejectsProofWithoutDerivativesAndPdfHasNone() throws Exception {
        account();String id=upload("bank.png","image/png",png());
        inspect(id,"stream: Eicar-Test-Signature FOUND\0",200);
        assertEquals("REJECTED",scan(id));
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_image_derivative where owner_kind='VOUCHER_PROOF'",Integer.class).intValue());
        mvc.perform(get(base+"/proofs/"+id+"/content").with(authentication(user))).andExpect(status().isLocked());
        String pdfId=upload("bank.pdf","application/pdf",pdf());inspect(pdfId,"stream: OK\0",200);
        assertEquals("CLEAN",scan(pdfId));
        mvc.perform(get(base+"/proofs/"+pdfId+"/content").with(authentication(user))).andExpect(status().isOk());
        mvc.perform(get(base+"/proofs/"+pdfId+"/content").param("variant","thumbnail").with(authentication(user))).andExpect(status().isNotFound());
    }
    @Test public void scannerNotConfiguredKeepsQuarantine() throws Exception {
        account();String id=upload("bank.png","image/png",png());
        mvc.perform(post(base+"/proofs/"+id+"/inspection").with(authentication(user)).with(csrf())).andExpect(status().isServiceUnavailable());
        assertEquals("QUARANTINED",scan(id));
    }
}

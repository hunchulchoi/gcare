package kr.gcare.web;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.sql.Timestamp;
import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;
import kr.gcare.config.*;
import kr.gcare.security.MemberRole;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.service.*;
import kr.gcare.support.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.*;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** ICARE-58 checkpoint 3: encrypted, scanned work-note attachments with the note's visibility rules. */
@RunWith(SpringJUnit4ClassRunner.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class WorkNoteAttachmentApiTest {
    private static final String NOTES="/api/work-notes";
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    @Autowired private CaregiverProfileService profiles;
    private MockMvc mvc;private JdbcTemplate jdbc;private Map<String,Object> policy;
    private final ObjectMapper json=new ObjectMapper();
    private final Authentication admin=member("att-admin","Synthetic",MemberRole.ADMIN);
    private final Authentication caregiver=member("att-caregiver","Synthetic",MemberRole.CAREGIVER);
    private final Authentication stranger=member("att-stranger","Synthetic",MemberRole.CAREGIVER);
    private String submission;
    private ServerSocket server;private final AtomicReference<String> reply=new AtomicReference<>("stream: OK\0");

    @Before public void setup() throws Exception {
        jdbc=new JdbcTemplate(dataSource);
        policy=new HashMap<>();policy.put("gcare.profile.required-fields","NONE");policy.put("gcare.profile.submission-policy-version","submission-test-v1");
        policy.put("gcare.credential.allowed-formats","PDF,PNG,JPEG");policy.put("gcare.credential.max-bytes","100000");policy.put("gcare.credential.image-max-pixels","1000000");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("att-test-policy",policy));
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "att-terms",1,"Synthetic","Test only",true,"CAREGIVER",true,new Timestamp(0));
        for(Authentication who:Arrays.asList(caregiver,stranger))
            for(Map<String,Object> c:consents.ownConsents(who))if(Boolean.TRUE.equals(c.get("required"))&&!Boolean.TRUE.equals(c.get("satisfied")))
                consents.changeOwn(who,(String)c.get("itemCode"),(Integer)c.get("documentVersion"),ConsentState.AGREED,(Long)c.get("revision"));
        CaregiverProfileInput input=new CaregiverProfileInput();input.expectedRevision=((Number)profiles.own(caregiver).get("revision")).longValue();input.selfIntroduction="v";
        long revision=((Number)profiles.replace(caregiver,input).get("revision")).longValue();
        ProfileSubmissionInput submitted=new ProfileSubmissionInput();submitted.expectedRevision=revision;
        submission=(String)profiles.submit(caregiver,UUID.randomUUID().toString(),submitted).get("submissionId");
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    @After public void stop() throws Exception {if(server!=null)server.close();}
    private void scanner() throws Exception {
        server=new ServerSocket(0,5,InetAddress.getByName("127.0.0.1"));
        Thread thread=new Thread(()->{while(!server.isClosed()){try(Socket socket=server.accept()){
            DataInputStream input=new DataInputStream(socket.getInputStream());byte[] command=new byte[10];input.readFully(command);
            int count;while((count=input.readInt())!=0)input.readFully(new byte[count]);
            socket.getOutputStream().write(reply.get().getBytes("US-ASCII"));socket.getOutputStream().flush();
        }catch(IOException ignored){ }}});
        thread.setDaemon(true);thread.start();
        policy.put("gcare.credential.scanner.provider","CLAMAV");policy.put("gcare.credential.scanner.host","127.0.0.1");
        policy.put("gcare.credential.scanner.port",String.valueOf(server.getLocalPort()));policy.put("gcare.credential.scanner.transport","LOOPBACK_TCP");
        policy.put("gcare.credential.scanner.timeout-ms","2000");
    }
    private String note(Authentication who,String visibility) throws Exception {
        String body="{\"subjectType\":\"PROFILE_SUBMISSION\",\"subjectId\":\""+submission+"\",\"visibility\":\""+visibility+"\",\"body\":\"첨부 메모\"}";
        return json.readTree(mvc.perform(post(NOTES).with(authentication(who)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content(body)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("noteId").asText();
    }
    private byte[] pdf(){return "%PDF-1.7\n합성 첨부\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);}
    private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder up(Authentication who,String noteId,String key,String name,String type,byte[] data) {
        return (org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder)fileUpload(NOTES+"/"+noteId+"/attachments")
            .file(new MockMultipartFile("file",name,type,data)).with(authentication(who)).with(csrf()).header("Idempotency-Key",key);
    }
    private JsonNode upload(Authentication who,String noteId,String name,String type,byte[] data,int status) throws Exception {
        return json.readTree(mvc.perform(up(who,noteId,UUID.randomUUID().toString(),name,type,data)).andExpect(status().is(status)).andExpect(header().string("Cache-Control","no-store"))
            .andReturn().getResponse().getContentAsString());
    }
    private String dl(String noteId,String id){return NOTES+"/"+noteId+"/attachments/"+id+"/content";}

    @Test public void uploadStaysQuarantinedWithoutScannerAndIsEncryptedAndLocked() throws Exception {
        String noteId=note(caregiver,"PUBLIC");byte[] data=pdf();
        JsonNode saved=upload(caregiver,noteId,"합성 서류.pdf","application/pdf",data,201);
        assertEquals("QUARANTINED",saved.get("status").asText());assertEquals("합성 서류.pdf",saved.get("filename").asText());assertEquals(data.length,saved.get("byteSize").asInt());
        String id=saved.get("attachmentId").asText();
        mvc.perform(get(dl(noteId,id)).with(authentication(caregiver))).andExpect(status().isLocked()).andExpect(content().string(containsString("WORK_NOTE_ATTACHMENT_QUARANTINED")));
        mvc.perform(get(dl(noteId,id)).with(authentication(admin))).andExpect(status().isLocked());
        byte[] stored=jdbc.queryForObject("select content_enc from gcare_work_note_attachment",byte[].class);
        assertFalse(new String(stored,java.nio.charset.StandardCharsets.ISO_8859_1).contains("%PDF"));
        assertFalse(new String(jdbc.queryForObject("select filename_enc from gcare_work_note_attachment",byte[].class),java.nio.charset.StandardCharsets.UTF_8).contains("합성"));
        JsonNode detail=json.readTree(mvc.perform(get(NOTES+"/"+noteId).with(authentication(admin))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1,detail.get("attachments").size());assertEquals("QUARANTINED",detail.get("attachments").get(0).get("status").asText());
    }
    @Test public void scannerCleanReleasesDownloadWithIntegrityAndVisibilityRules() throws Exception {
        scanner();String publicNote=note(caregiver,"PUBLIC"),internal=note(admin,"INTERNAL");byte[] data=pdf();
        JsonNode saved=upload(caregiver,publicNote,"ok.pdf","application/pdf",data,201);assertEquals("CLEAN",saved.get("status").asText());
        String id=saved.get("attachmentId").asText();
        for(Authentication who:Arrays.asList(caregiver,admin))
            assertArrayEquals(data,mvc.perform(get(dl(publicNote,id)).with(authentication(who))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsByteArray());
        mvc.perform(get(dl(publicNote,id)).with(authentication(stranger))).andExpect(status().isNotFound());
        mvc.perform(get(dl(publicNote,id)).with(anonymous())).andExpect(status().isUnauthorized());
        mvc.perform(get(dl(UUID.randomUUID().toString(),id)).with(authentication(admin))).andExpect(status().isNotFound());
        mvc.perform(get(dl(internal,id)).with(authentication(admin))).andExpect(status().isNotFound());
        JsonNode hidden=upload(admin,internal,"adm.pdf","application/pdf",data,201);String hiddenId=hidden.get("attachmentId").asText();
        mvc.perform(get(dl(internal,hiddenId)).with(authentication(admin))).andExpect(status().isOk());
        mvc.perform(get(dl(internal,hiddenId)).with(authentication(caregiver))).andExpect(status().isNotFound());
        mvc.perform(get(dl(publicNote,hiddenId)).with(authentication(admin))).andExpect(status().isNotFound());
        jdbc.update("update gcare_work_note_attachment set content_checksum=? where attachment_id=?","0000000000000000000000000000000000000000000000000000000000000000",id);
        mvc.perform(get(dl(publicNote,id)).with(authentication(admin))).andExpect(status().isServiceUnavailable());
    }
    @Test public void malwareIsRejectedAndNeverDownloadable() throws Exception {
        scanner();reply.set("stream: Synthetic-Signature FOUND\0");String noteId=note(caregiver,"PUBLIC");
        JsonNode saved=upload(caregiver,noteId,"bad.pdf","application/pdf",pdf(),201);assertEquals("REJECTED",saved.get("status").asText());
        mvc.perform(get(dl(noteId,saved.get("attachmentId").asText())).with(authentication(admin))).andExpect(status().isLocked()).andExpect(content().string(containsString("WORK_NOTE_ATTACHMENT_REJECTED")));
        mvc.perform(post(NOTES+"/"+noteId+"/attachments/"+saved.get("attachmentId").asText()+"/inspection").with(authentication(caregiver)).with(csrf())).andExpect(status().isConflict());
    }
    private JsonNode inspect(Authentication who,String noteId,String id,int status) throws Exception {
        return json.readTree(mvc.perform(post(NOTES+"/"+noteId+"/attachments/"+id+"/inspection").with(authentication(who)).with(csrf())).andExpect(status().is(status))
            .andReturn().getResponse().getContentAsString());
    }
    @Test public void authorCanReinspectQuarantinedFileOnceScannerIsAvailable() throws Exception {
        String noteId=note(caregiver,"PUBLIC");String id=upload(caregiver,noteId,"later.pdf","application/pdf",pdf(),201).get("attachmentId").asText();
        JsonNode waiting=inspect(caregiver,noteId,id,200);assertEquals("QUARANTINED",waiting.get("status").asText());assertEquals("SCANNER_UNAVAILABLE",waiting.get("inspectionOutcome").asText());
        scanner();
        inspect(admin,noteId,id,403);
        JsonNode released=inspect(caregiver,noteId,id,200);assertEquals("CLEAN",released.get("status").asText());assertEquals("AV_PASSED",released.get("inspectionOutcome").asText());
        mvc.perform(get(dl(noteId,id)).with(authentication(caregiver))).andExpect(status().isOk());
    }
    @Test public void onlyTheAuthorUploadsAndInvalidFilesAreRejected() throws Exception {
        String noteId=note(caregiver,"PUBLIC"),adminInternal=note(admin,"INTERNAL");
        upload(admin,noteId,"a.pdf","application/pdf",pdf(),403);
        upload(stranger,noteId,"a.pdf","application/pdf",pdf(),404);
        upload(caregiver,adminInternal,"a.pdf","application/pdf",pdf(),404);
        upload(caregiver,UUID.randomUUID().toString(),"a.pdf","application/pdf",pdf(),404);
        upload(caregiver,noteId,"a.pdf","application/pdf","not a pdf".getBytes(),400);
        upload(caregiver,noteId,"a.txt","text/plain",pdf(),400);
        upload(caregiver,noteId,"a.png","application/pdf",pdf(),400);
        upload(caregiver,noteId,"a.pdf","application/pdf",new byte[0],400);
        upload(caregiver,noteId,"../a.pdf","application/pdf",pdf(),400);
        byte[] big=new byte[100001];System.arraycopy(pdf(),0,big,0,pdf().length);upload(caregiver,noteId,"big.pdf","application/pdf",big,413);
        mvc.perform(fileUpload(NOTES+"/"+noteId+"/attachments").file(new MockMultipartFile("file","a.pdf","application/pdf",pdf())).with(authentication(caregiver))
            .header("Idempotency-Key",UUID.randomUUID().toString())).andExpect(status().isForbidden());
        mvc.perform(up(caregiver,noteId,"bad-key","a.pdf","application/pdf",pdf())).andExpect(status().isBadRequest());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_work_note_attachment",Integer.class).intValue());
    }
    @Test public void perNoteLimitAndIdempotentReplay() throws Exception {
        String noteId=note(caregiver,"PUBLIC");String key=UUID.randomUUID().toString();
        JsonNode first=json.readTree(mvc.perform(up(caregiver,noteId,key,"a.pdf","application/pdf",pdf())).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        JsonNode again=json.readTree(mvc.perform(up(caregiver,noteId,key,"a.pdf","application/pdf",pdf())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(first.get("attachmentId"),again.get("attachmentId"));
        byte[] other=(new String(pdf(),java.nio.charset.StandardCharsets.UTF_8)+"x").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        mvc.perform(up(caregiver,noteId,key,"a.pdf","application/pdf",other)).andExpect(status().isConflict());
        upload(caregiver,noteId,"b.pdf","application/pdf",pdf(),201);upload(caregiver,noteId,"c.pdf","application/pdf",pdf(),201);
        upload(caregiver,noteId,"d.pdf","application/pdf",pdf(),409);
        assertEquals(3,jdbc.queryForObject("select count(*) from gcare_work_note_attachment",Integer.class).intValue());
    }
    @Test public void cleanImagesGetEncryptedThumbnailAndDisplayDerivatives() throws Exception {
        scanner();String noteId=note(caregiver,"PUBLIC");byte[] original=TestImages.bytes("png",1000,500);
        JsonNode saved=upload(caregiver,noteId,"photo.png","image/png",original,201);String id=saved.get("attachmentId").asText();
        assertEquals("CLEAN",saved.get("status").asText());assertTrue(saved.get("image").asBoolean());
        assertEquals(2,jdbc.queryForObject("select count(*) from gcare_image_derivative where owner_kind='WORK_NOTE_ATTACHMENT' and owner_ref=?",Integer.class,id).intValue());
        byte[] thumb=mvc.perform(get(dl(noteId,id)).param("variant","thumbnail").with(authentication(admin))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsByteArray();
        java.awt.image.BufferedImage image=javax.imageio.ImageIO.read(new ByteArrayInputStream(thumb));assertEquals(320,image.getWidth());
        mvc.perform(get(dl(noteId,id)).param("variant","display").with(authentication(caregiver))).andExpect(status().isOk());
        mvc.perform(get(dl(noteId,id)).param("variant","huge").with(authentication(caregiver))).andExpect(status().isBadRequest());
        mvc.perform(get(dl(noteId,id)).param("variant","thumbnail").with(authentication(stranger))).andExpect(status().isNotFound());
        String pdfId=upload(caregiver,noteId,"doc.pdf","application/pdf",pdf(),201).get("attachmentId").asText();
        mvc.perform(get(dl(noteId,pdfId)).param("variant","thumbnail").with(authentication(caregiver))).andExpect(status().isNotFound());
        jdbc.update("update gcare_work_note_attachment set scan_status='QUARANTINED' where attachment_id=?",id);
        mvc.perform(get(dl(noteId,id)).param("variant","thumbnail").with(authentication(admin))).andExpect(status().isLocked());
    }
}

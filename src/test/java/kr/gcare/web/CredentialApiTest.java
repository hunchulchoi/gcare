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
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.*;
import org.springframework.jdbc.core.JdbcTemplate;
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

@RunWith(SpringJUnit4ClassRunner.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class CredentialApiTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    @Autowired private kr.gcare.service.CredentialInspectionProbe inspections;
    @Autowired private kr.gcare.service.CredentialInspectionTransactions inspectionTransactions;
    private MockMvc mvc; private JdbcTemplate jdbc;
    private final ObjectMapper json = new ObjectMapper();
    private final Authentication user = member("credential-owner", "Test", MemberRole.CAREGIVER);
    private Map<String,Object> policy;

    @Before public void setup() {
        jdbc=new JdbcTemplate(dataSource);
        jdbc.execute("alter table gcare_consent_history drop constraint if exists test_history_revision");
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms",1,"Test","Synthetic",true,"CAREGIVER",true,new Timestamp(0));
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);
        policy=new HashMap<>();policy.put("gcare.credential.storage-mode","JPA_BLOB");
        policy.put("gcare.credential.document-types","QUALIFICATION,CAREER,CRIMINAL");
        policy.put("gcare.credential.allowed-formats","PDF");policy.put("gcare.credential.max-bytes","4096");
        policy.put("gcare.consent.credential-item-code","terms");
        ((ConfigurableEnvironment)context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("profile-test-policy",policy));
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    private void working() throws Exception {
        mvc.perform(put("/api/caregiver/profile").with(authentication(user)).with(csrf()).contentType("application/json")
            .content("{\"selfIntroduction\":\"synthetic\",\"expectedRevision\":-1}")).andExpect(status().isOk());
    }
    private byte[] file() { return "%PDF-1.7\nsynthetic\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII); }
    private JsonNode upload(String key,String name) throws Exception {
        return json.readTree(mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions")
            .file(new org.springframework.mock.web.MockMultipartFile("file",name,"application/pdf",file()))
            .with(authentication(user)).with(csrf()).header("Idempotency-Key",key))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }
    @Test public void uploadsEncryptedQuarantineWithImmutableVersionsAndIdempotency() throws Exception {
        working();String key=UUID.randomUUID().toString();JsonNode a=upload(key,"synthetic.pdf"),b=upload(key,"synthetic.pdf");
        assertEquals(a.get("credentialId"),b.get("credentialId"));assertEquals("QUARANTINED",a.get("scanStatus").asText());
        JsonNode next=upload(UUID.randomUUID().toString(),"replacement.pdf");assertEquals(2,next.get("documentVersion").asInt());
        assertEquals(Integer.valueOf(2),jdbc.queryForObject("select count(*) from gcare_credential_doc",Integer.class));
        byte[] bytes=jdbc.queryForObject("select content_enc from gcare_credential_doc where credential_id=?",byte[].class,a.get("credentialId").asText());
        assertFalse(new String(bytes,java.nio.charset.StandardCharsets.UTF_8).contains("synthetic"));
        mvc.perform(get("/api/caregiver/credentials").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("synthetic.pdf"))).andExpect(content().string(not(containsString("content_enc"))));
    }
    @Test public void unsupportedResponseFormatDoesNotUploadCredential() throws Exception {
        working();
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions")
            .file(new org.springframework.mock.web.MockMultipartFile("file","synthetic.pdf","application/pdf",file()))
            .with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString()).accept("application/xml"))
            .andExpect(status().isNotAcceptable());
        assertEquals(0,jdbc.queryForObject("select count(*) from gcare_credential_doc",Integer.class).intValue());
    }
    @Test public void foreignMembersCannotReadAndQuarantineCannotDownload() throws Exception {
        working();String id=upload(UUID.randomUUID().toString(),"synthetic.pdf").get("credentialId").asText();
        mvc.perform(get("/api/caregiver/credentials/versions/"+id+"/content").with(authentication(user))).andExpect(status().isLocked());
        Authentication other=member("other-credential","Test",MemberRole.CAREGIVER);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        mvc.perform(get("/api/caregiver/credentials/versions/"+id).with(authentication(other))).andExpect(status().isNotFound());
        mvc.perform(get("/api/caregiver/credentials/versions/"+id+"/content").with(authentication(other))).andExpect(status().isNotFound());
    }
    @Test public void missingStorageOrSpecificConsentPolicyCannotUpload() throws Exception {
        working();policy.put("gcare.credential.storage-mode","");
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","synthetic.pdf","application/pdf",file()))
            .with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())).andExpect(status().isServiceUnavailable());
        policy.put("gcare.credential.storage-mode","JPA_BLOB");policy.put("gcare.consent.credential-item-code","");
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","synthetic.pdf","application/pdf",file()))
            .with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())).andExpect(status().isServiceUnavailable());
    }
    @Test public void malformedOrTooLargeFilesCsrfAndReusedKeysAreRejected() throws Exception {
        working();String key=UUID.randomUUID().toString();upload(key,"synthetic.pdf");
        byte[] changed="%PDF-1.7\nchanged\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","synthetic.pdf","application/pdf",changed))
            .with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",key)).andExpect(status().isConflict());
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","different.pdf","application/pdf",file()))
            .with(authentication(user)).with(csrf()).header("Idempotency-Key",key)).andExpect(status().isConflict());
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","script.pdf","application/pdf",new byte[]{1,2,3}))
            .with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())).andExpect(status().isBadRequest());
        policy.put("gcare.credential.max-bytes","10");
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","synthetic.pdf","application/pdf",file()))
            .with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString())).andExpect(status().isPayloadTooLarge());
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","synthetic.pdf","application/pdf",file()))
            .with(authentication(user)).header("Idempotency-Key",UUID.randomUUID().toString())).andExpect(status().isForbidden());
    }
    @Test public void actualStreamLimitAndUnknownMultipartInputsAreEnforced() throws Exception {
        working();policy.put("gcare.credential.max-bytes","10");
        org.springframework.mock.web.MockMultipartFile misleading=new org.springframework.mock.web.MockMultipartFile("file","synthetic.pdf","application/pdf",file()) {
            @Override public long getSize(){return 1;}
        };
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(misleading).with(authentication(user)).with(csrf().asHeader())
            .header("Idempotency-Key",UUID.randomUUID().toString())).andExpect(status().isPayloadTooLarge());
        policy.put("gcare.credential.max-bytes","4096");
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","synthetic.pdf","application/pdf",file()))
            .param("scanStatus","CLEAN").with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",UUID.randomUUID().toString()))
            .andExpect(status().isBadRequest());
    }
    @Test public void profileClearKeepsEvidenceVersionsAndConsentWithdrawalStopsAccess() throws Exception {
        working();String id=upload(UUID.randomUUID().toString(),"synthetic.pdf").get("credentialId").asText();
        policy.put("gcare.profile.deletion-mode","CLEAR_WORKING");
        JsonNode current=json.readTree(mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andReturn().getResponse().getContentAsString());
        mvc.perform(delete("/api/caregiver/profile").with(authentication(user)).with(csrf().asHeader()).header("If-Match","\""+current.get("revision").asLong()+"\""))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/caregiver/credentials/versions/"+id).with(authentication(user))).andExpect(status().isOk());
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get("/api/caregiver/credentials/versions/"+id).with(authentication(user))).andExpect(status().isForbidden());
        assertEquals(Integer.valueOf(1),jdbc.queryForObject("select count(*) from gcare_credential_doc",Integer.class));
    }
    @Test public void uploadSelectsNewestAndChangingSelectionTouchesWorkingRevision() throws Exception {
        working();JsonNode first=upload(UUID.randomUUID().toString(),"first.pdf"),second=upload(UUID.randomUUID().toString(),"second.pdf");
        JsonNode selection=json.readTree(mvc.perform(get("/api/caregiver/credentials/QUALIFICATION/selection").with(authentication(user)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(second.get("credentialId"),selection.get("credentialId"));
        JsonNode before=json.readTree(mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andReturn().getResponse().getContentAsString());
        String body="{\"credentialId\":\""+first.get("credentialId").asText()+"\",\"expectedRevision\":"+selection.get("revision").asLong()+"}";
        mvc.perform(put("/api/caregiver/credentials/QUALIFICATION/selection").with(authentication(user)).with(csrf().asHeader()).contentType("application/json")
            .content(body)).andExpect(status().isOk());
        mvc.perform(put("/api/caregiver/credentials/QUALIFICATION/selection").with(authentication(user)).with(csrf().asHeader()).contentType("application/json")
            .content(body)).andExpect(status().isOk());
        JsonNode after=json.readTree(mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andReturn().getResponse().getContentAsString());
        assertEquals(before.get("revision").asLong()+1,after.get("revision").asLong());
    }
    @Test public void archiveClearsCurrentSelectionAndKeepsOriginalVersion() throws Exception {
        working();JsonNode doc=upload(UUID.randomUUID().toString(),"synthetic.pdf");String id=doc.get("credentialId").asText();
        mvc.perform(delete("/api/caregiver/credentials/versions/"+id).with(authentication(user)).with(csrf().asHeader()).header("If-Match","\"0\""))
            .andExpect(status().isServiceUnavailable());
        policy.put("gcare.credential.deletion-mode","ARCHIVE");
        mvc.perform(delete("/api/caregiver/credentials/versions/"+id).with(authentication(user)).with(csrf().asHeader()).header("If-Match","\"7\""))
            .andExpect(status().isPreconditionFailed());
        mvc.perform(delete("/api/caregiver/credentials/versions/"+id).with(authentication(user)).with(csrf().asHeader()).header("If-Match","\"0\""))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/caregiver/credentials/QUALIFICATION/selection").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("\"credentialId\":null")));
        mvc.perform(get("/api/caregiver/credentials/versions/"+id).with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"archived\":true")));
        assertEquals(Integer.valueOf(1),jdbc.queryForObject("select count(*) from gcare_credential_doc",Integer.class));
    }
    @Test public void selectedQuarantineBlocksNewProfileSubmissionButLeavesDraftEditable() throws Exception {
        working();upload(UUID.randomUUID().toString(),"synthetic.pdf");
        policy.put("gcare.profile.required-fields","NONE");policy.put("gcare.profile.submission-policy-version","synthetic-v1");
        JsonNode current=json.readTree(mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andReturn().getResponse().getContentAsString());
        mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).with(csrf().asHeader())
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content("{\"expectedRevision\":"+current.get("revision").asLong()+"}"))
            .andExpect(status().isLocked());
        mvc.perform(get("/api/caregiver/profile/form-policy").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"submissionAvailable\":false")));
    }
    @Test public void submissionKeepsOriginalCredentialReferenceAfterReplacementAndArchive() throws Exception {
        working();JsonNode first=upload(UUID.randomUUID().toString(),"first.pdf");String id=first.get("credentialId").asText();
        // Synthetic scanner state exercises FK snapshots; it does not prove a scanner inspected this file.
        jdbc.update("update gcare_credential_doc set scan_status=? where credential_id=?","CLEAN",id);
        policy.put("gcare.profile.required-fields","NONE");policy.put("gcare.profile.submission-policy-version","synthetic-v1");
        JsonNode profile=json.readTree(mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andReturn().getResponse().getContentAsString());
        JsonNode submitted=json.readTree(mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).with(csrf().asHeader())
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content("{\"expectedRevision\":"+profile.get("revision").asLong()+"}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertEquals(id,submitted.get("credentialIds").get(0).asText());
        upload(UUID.randomUUID().toString(),"second.pdf");policy.put("gcare.credential.deletion-mode","ARCHIVE");
        mvc.perform(delete("/api/caregiver/credentials/versions/"+id).with(authentication(user)).with(csrf().asHeader()).header("If-Match","\"0\""))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/caregiver/profile/submissions/"+submitted.get("submissionId").asText()).with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString(id)));
        assertEquals(Integer.valueOf(1),jdbc.queryForObject("select count(*) from gcare_profile_submission_credential where credential_id=?",Integer.class,id));
    }
    @Test public void optionalEvidenceConsentWithdrawalBlocksSubmission() throws Exception {
        working();
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "proof",1,"Synthetic","Synthetic",false,"CAREGIVER",true,new Timestamp(0));
        consents.changeOwn(user,"proof",1,ConsentState.AGREED,-1L);policy.put("gcare.consent.credential-item-code","proof");
        String id=upload(UUID.randomUUID().toString(),"synthetic.pdf").get("credentialId").asText();
        jdbc.update("update gcare_credential_doc set scan_status=? where credential_id=?","CLEAN",id);
        consents.changeOwn(user,"proof",1,ConsentState.WITHDRAWN,0L);
        policy.put("gcare.profile.required-fields","NONE");policy.put("gcare.profile.submission-policy-version","synthetic-v1");
        JsonNode profile=json.readTree(mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andReturn().getResponse().getContentAsString());
        mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).with(csrf().asHeader())
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content("{\"expectedRevision\":"+profile.get("revision").asLong()+"}"))
            .andExpect(status().isForbidden());
    }
    @Test public void inspectionRejectsTamperedHashBeforeScannerConnection() throws Exception {
        working();String id=upload(UUID.randomUUID().toString(),"synthetic.pdf").get("credentialId").asText();
        jdbc.update("update gcare_credential_doc set content_checksum=? where credential_id=?","changed",id);
        kr.gcare.service.CredentialFailure error=assertThrows(kr.gcare.service.CredentialFailure.class,()->inspections.inspectOwn(user,id));
        assertEquals("CREDENTIAL_INTEGRITY_FAILURE",error.getCode());
        assertEquals("QUARANTINED",jdbc.queryForObject("select scan_status from gcare_credential_doc where credential_id=?",String.class,id));
    }
    @Test public void validatedCleanScanReleasesQuarantineToClean() throws Exception {
        inspectionRoundTrip("stream: OK\0","AV_PASSED","CLEAN",1);
    }
    @Test public void cleanFileIsNotInspectedAgainAndSameKeyReturnsOriginalResult() throws Exception {
        String[] done=inspectionRoundTrip("stream: OK\0","AV_PASSED","CLEAN",1);String uri="/api/caregiver/credentials/versions/"+done[0]+"/inspections";
        mvc.perform(post(uri).with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",done[1])
            .contentType("application/json").content("{\"expectedRevision\":0}"))
            .andExpect(status().isOk()).andExpect(content().string(containsString(done[2])));
        mvc.perform(post(uri).with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",UUID.randomUUID().toString())
            .contentType("application/json").content("{\"expectedRevision\":1}"))
            .andExpect(status().isConflict()).andExpect(content().string(containsString("CREDENTIAL_INSPECTION_CLOSED")));
        assertEquals(Integer.valueOf(1),jdbc.queryForObject("select count(*) from gcare_credential_inspection",Integer.class));
        assertEquals("CLEAN",jdbc.queryForObject("select scan_status from gcare_credential_doc where credential_id=?",String.class,done[0]));
    }
    @Test public void ownerDownloadsOnlyCleanOwnFile() throws Exception {
        String[] done=inspectionRoundTrip("stream: OK\0","AV_PASSED","CLEAN",1);String uri="/api/caregiver/credentials/versions/"+done[0]+"/content";
        MvcResult download=mvc.perform(get(uri).with(authentication(user))).andExpect(status().isOk())
            .andExpect(header().string("Content-Type",startsWith("application/pdf"))).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(header().string("Content-Disposition",containsString("synthetic.pdf"))).andReturn();
        assertArrayEquals(file(),download.getResponse().getContentAsByteArray());
        Authentication other=member("foreign-download","Test",MemberRole.CAREGIVER);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        mvc.perform(get(uri).with(authentication(other))).andExpect(status().isNotFound());
        mvc.perform(get(uri).with(authentication(member("reviewer","Test",MemberRole.ADMIN)))).andExpect(status().isForbidden());
        jdbc.update("update gcare_credential_doc set scan_status=? where credential_id=?","REJECTED",done[0]);
        mvc.perform(get(uri).with(authentication(user))).andExpect(status().isLocked()).andExpect(content().string(not(containsString("synthetic"))));
        jdbc.update("update gcare_credential_doc set scan_status=? where credential_id=?","CLEAN",done[0]);
        policy.put("gcare.credential.deletion-mode","ARCHIVE");
        mvc.perform(delete("/api/caregiver/credentials/versions/"+done[0]).with(authentication(user)).with(csrf().asHeader()).header("If-Match","\"1\""))
            .andExpect(status().isNoContent());
        mvc.perform(get(uri).with(authentication(user))).andExpect(status().isLocked());
    }
    @Test public void adminDownloadsCleanFileOnlyThroughMatchingSubmission() throws Exception {
        String[] done=inspectionRoundTrip("stream: OK\0","AV_PASSED","CLEAN",1);
        policy.put("gcare.profile.required-fields","NONE");policy.put("gcare.profile.submission-policy-version","synthetic-v1");
        JsonNode profile=json.readTree(mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andReturn().getResponse().getContentAsString());
        String submission=json.readTree(mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).with(csrf().asHeader())
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content("{\"expectedRevision\":"+profile.get("revision").asLong()+"}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("submissionId").asText();
        Authentication admin=member("reviewer","Test",MemberRole.ADMIN);
        String uri="/api/admin/profile-submissions/"+submission+"/credentials/"+done[0]+"/content";
        MvcResult download=mvc.perform(get(uri).with(authentication(admin))).andExpect(status().isOk())
            .andExpect(header().string("Content-Type",startsWith("application/pdf"))).andExpect(header().string("Cache-Control","no-store")).andReturn();
        assertArrayEquals(file(),download.getResponse().getContentAsByteArray());
        mvc.perform(get(uri).with(authentication(user))).andExpect(status().isForbidden());
        String unlinked=upload(UUID.randomUUID().toString(),"other.pdf").get("credentialId").asText();
        jdbc.update("update gcare_credential_doc set scan_status=? where credential_id=?","CLEAN",unlinked);
        mvc.perform(get("/api/admin/profile-submissions/"+submission+"/credentials/"+unlinked+"/content").with(authentication(admin))).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/profile-submissions/"+UUID.randomUUID()+"/credentials/"+done[0]+"/content").with(authentication(admin))).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/profile-submissions/"+submission+"/credentials/not-a-uuid/content").with(authentication(admin))).andExpect(status().isBadRequest());
        jdbc.update("update gcare_credential_doc set scan_status=? where credential_id=?","QUARANTINED",done[0]);
        mvc.perform(get(uri).with(authentication(admin))).andExpect(status().isLocked()).andExpect(content().string(not(containsString("synthetic"))));
    }
    @Test public void stalePendingInspectionIsRecoveredOnceAndActivePendingBlocksDuplicates() throws Exception {
        working();String id=upload(UUID.randomUUID().toString(),"synthetic.pdf").get("credentialId").asText();
        policy.put("gcare.credential.scanner.policy-version","synthetic-v1");String firstKey=UUID.randomUUID().toString();
        kr.gcare.persistence.credential.CredentialInspection first=inspectionTransactions.begin(user,id,firstKey,0);
        assertEquals("CREDENTIAL_INSPECTION_PENDING",assertThrows(kr.gcare.service.CredentialFailure.class,
            ()->inspectionTransactions.begin(user,id,UUID.randomUUID().toString(),0)).getCode());
        policy.put("gcare.credential.scanner.pending-lease-ms","120000");
        assertEquals("CREDENTIAL_INSPECTION_PENDING",assertThrows(kr.gcare.service.CredentialFailure.class,
            ()->inspectionTransactions.begin(user,id,UUID.randomUUID().toString(),0)).getCode());
        // Simulates a process that stopped after recording the start of the attempt.
        Timestamp started=jdbc.queryForObject("select started_at from gcare_credential_inspection where inspection_id=?",Timestamp.class,first.getInspectionId());
        jdbc.update("update gcare_credential_inspection set started_at=? where inspection_id=?",new Timestamp(started.getTime()-600000),first.getInspectionId());
        String secondKey=UUID.randomUUID().toString();
        kr.gcare.persistence.credential.CredentialInspection second=inspectionTransactions.begin(user,id,secondKey,0);
        assertNotEquals(first.getInspectionId(),second.getInspectionId());assertFalse(second.isComplete());
        Map<String,Object> abandoned=jdbc.queryForMap("select outcome,failure_code,finished_at from gcare_credential_inspection where inspection_id=?",first.getInspectionId());
        assertEquals("SCANNER_UNAVAILABLE",abandoned.get("OUTCOME"));assertEquals("CREDENTIAL_INSPECTION_ABANDONED",abandoned.get("FAILURE_CODE"));assertNotNull(abandoned.get("FINISHED_AT"));
        assertEquals("CREDENTIAL_INSPECTION_PENDING",assertThrows(kr.gcare.service.CredentialFailure.class,
            ()->inspectionTransactions.begin(user,id,UUID.randomUUID().toString(),0)).getCode());
        Map<String,Object> late=inspectionTransactions.finish(user,first.getInspectionId(),null,null);
        assertEquals("SCANNER_UNAVAILABLE",late.get("outcome"));assertEquals("CREDENTIAL_INSPECTION_ABANDONED",late.get("failureCode"));
        assertTrue(inspectionTransactions.begin(user,id,firstKey,0).isComplete());
        assertEquals("SCANNER_UNAVAILABLE",inspectionTransactions.finish(user,second.getInspectionId(),null,"CREDENTIAL_SCANNER_UNAVAILABLE").get("outcome"));
        assertFalse(inspectionTransactions.begin(user,id,UUID.randomUUID().toString(),0).isComplete());
        assertEquals(Integer.valueOf(3),jdbc.queryForObject("select count(*) from gcare_credential_inspection",Integer.class));
        assertEquals(Integer.valueOf(1),jdbc.queryForObject("select count(*) from gcare_credential_inspection where finished_at is null",Integer.class));
        assertEquals("QUARANTINED",jdbc.queryForObject("select scan_status from gcare_credential_doc where credential_id=?",String.class,id));
    }
    @Test public void concurrentInspectionStartsForSameFileCreateOneAttempt() throws Exception {
        working();String id=upload(UUID.randomUUID().toString(),"synthetic.pdf").get("credentialId").asText();
        policy.put("gcare.credential.scanner.policy-version","synthetic-v1");
        java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(4);
        java.util.concurrent.CountDownLatch start=new java.util.concurrent.CountDownLatch(1);
        try {
            List<java.util.concurrent.Future<String>> results=new ArrayList<>();
            for(int index=0;index<4;index++)results.add(pool.submit(()->{start.await();
                try{inspectionTransactions.begin(user,id,UUID.randomUUID().toString(),0);return "STARTED";}
                catch(kr.gcare.service.CredentialFailure failure){return failure.getCode();}}));
            start.countDown();List<String> codes=new ArrayList<>();for(java.util.concurrent.Future<String> result:results)codes.add(result.get(10,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1,Collections.frequency(codes,"STARTED"));assertEquals(3,Collections.frequency(codes,"CREDENTIAL_INSPECTION_PENDING"));
            assertEquals(Integer.valueOf(1),jdbc.queryForObject("select count(*) from gcare_credential_inspection",Integer.class));
        } finally {pool.shutdownNow();}
    }
    @Test public void malwareResultRejectsFileAndAdvancesSelectedWorkingVersion() throws Exception {
        inspectionRoundTrip("stream: Synthetic-Signature FOUND\0","MALWARE_FOUND","REJECTED",1);
    }
    private String[] inspectionRoundTrip(String reply,String outcome,String status,long revision) throws Exception {
        working();String id=upload(UUID.randomUUID().toString(),"synthetic.pdf").get("credentialId").asText();
        return inspectionRoundTrip(reply,outcome,status,revision,id,file());
    }
    private String[] inspectionRoundTrip(String reply,String outcome,String status,long revision,String id,byte[] expectedBody) throws Exception {
        String key=UUID.randomUUID().toString();
        try(java.net.ServerSocket server=new java.net.ServerSocket(0,1,java.net.InetAddress.getByName("127.0.0.1"))){
            java.util.concurrent.ExecutorService executor=java.util.concurrent.Executors.newSingleThreadExecutor();
            java.util.concurrent.Future<byte[]> received=executor.submit(()->{try(java.net.Socket socket=server.accept()){
                java.io.DataInputStream input=new java.io.DataInputStream(socket.getInputStream());byte[] command=new byte[10];input.readFully(command);
                assertArrayEquals("zINSTREAM\0".getBytes("US-ASCII"),command);
                java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();int count;
                while((count=input.readInt())!=0){byte[] part=new byte[count];input.readFully(part);bytes.write(part);}
                socket.getOutputStream().write(reply.getBytes("US-ASCII"));return bytes.toByteArray();
            }});
            policy.put("gcare.credential.scanner.provider","CLAMAV");policy.put("gcare.credential.scanner.host","127.0.0.1");
            policy.put("gcare.credential.scanner.port",String.valueOf(server.getLocalPort()));policy.put("gcare.credential.scanner.transport","LOOPBACK_TCP");
            policy.put("gcare.credential.scanner.timeout-ms","1000");
            policy.put("gcare.credential.scanner.policy-version","synthetic-v1");
            try {
                JsonNode result=json.readTree(mvc.perform(post("/api/caregiver/credentials/versions/"+id+"/inspections")
                    .with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",key)
                    .contentType("application/json").content("{\"expectedRevision\":0}"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
                assertEquals(outcome,result.get("outcome").asText());
                assertEquals(id,result.get("credentialId").asText());assertEquals(0,result.get("sourceRevision").asLong());
                assertArrayEquals(expectedBody,received.get(2,java.util.concurrent.TimeUnit.SECONDS));
                assertEquals(status,jdbc.queryForObject("select scan_status from gcare_credential_doc where credential_id=?",String.class,id));
                assertEquals(Long.valueOf(revision),jdbc.queryForObject("select revision from gcare_credential_doc where credential_id=?",Long.class,id));
                assertEquals(Long.valueOf(1+revision),jdbc.queryForObject("select revision from gcare_profile_working where member_id=?",Long.class,"credential-owner"));
                return new String[]{id,key,result.get("inspectionId").asText()};
            } finally {executor.shutdownNow();}
        }
    }
    @Test public void inspectionRequestRecordsFailureAndRetriesSameAttempt() throws Exception {
        working();String id=upload(UUID.randomUUID().toString(),"synthetic.pdf").get("credentialId").asText();
        policy.put("gcare.credential.scanner.policy-version","synthetic-v1");String key=UUID.randomUUID().toString();
        String uri="/api/caregiver/credentials/versions/"+id+"/inspections";
        MvcResult first=mvc.perform(post(uri).with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",key)
            .contentType("application/json").content("{\"expectedRevision\":0}"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("SCANNER_UNAVAILABLE"))).andReturn();
        JsonNode a=json.readTree(first.getResponse().getContentAsString());
        JsonNode b=json.readTree(mvc.perform(post(uri).with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",key)
            .contentType("application/json").content("{\"expectedRevision\":0}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(a.get("inspectionId"),b.get("inspectionId"));
        assertEquals(Integer.valueOf(1),jdbc.queryForObject("select count(*) from gcare_credential_inspection",Integer.class));
        mvc.perform(get(uri).with(authentication(user))).andExpect(status().isOk()).andExpect(content().string(containsString("synthetic-v1")));
        assertEquals("QUARANTINED",jdbc.queryForObject("select scan_status from gcare_credential_doc where credential_id=?",String.class,id));
    }
    @Test public void inspectionFinishDiscardsArchivedSourceAndRecordsConsentChange() throws Exception {
        working();String id=upload(UUID.randomUUID().toString(),"synthetic.pdf").get("credentialId").asText();
        policy.put("gcare.credential.scanner.policy-version","synthetic-v1");policy.put("gcare.credential.deletion-mode","ARCHIVE");
        kr.gcare.persistence.credential.CredentialInspection first=inspectionTransactions.begin(user,id,UUID.randomUUID().toString(),0);
        mvc.perform(delete("/api/caregiver/credentials/versions/"+id).with(authentication(user)).with(csrf().asHeader()).header("If-Match","\"0\""))
            .andExpect(status().isNoContent());
        assertEquals("OUTDATED",inspectionTransactions.finish(user,first.getInspectionId(),null,"CREDENTIAL_SCANNER_UNAVAILABLE").get("outcome"));
        String next=upload(UUID.randomUUID().toString(),"second.pdf").get("credentialId").asText();
        kr.gcare.persistence.credential.CredentialInspection second=inspectionTransactions.begin(user,next,UUID.randomUUID().toString(),0);
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);
        assertEquals("AUTHORIZATION_CHANGED",inspectionTransactions.finish(user,second.getInspectionId(),null,null).get("outcome"));
        assertEquals("QUARANTINED",jdbc.queryForObject("select scan_status from gcare_credential_doc where credential_id=?",String.class,next));
    }
    @Test public void credentialPageAndServerFiltersUseOwnedWholeResult() throws Exception {
        working();upload(UUID.randomUUID().toString(),"first.pdf");upload(UUID.randomUUID().toString(),"second.pdf");
        mvc.perform(get("/caregiver/credentials").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("data-credential-manager")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")));
        mvc.perform(get("/api/caregiver/credentials/form-policy").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"uploadAvailable\":true")));
        JsonNode result=json.readTree(mvc.perform(get("/api/caregiver/credentials?q=2&size=1&sort=documentVersion,asc")
            .with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1,result.get("total").asInt());assertEquals(2,result.get("items").get(0).get("documentVersion").asInt());
        mvc.perform(get("/api/caregiver/credentials?scanStatus=REJECTED").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(content().string(containsString("\"total\":0")));
        mvc.perform(get("/api/caregiver/credentials?sort=content,asc").with(authentication(user))).andExpect(status().isBadRequest());
    }
    @Test public void fullInspectionHistoryPagesBeyondTwentyAndFiltersBeforePaging() throws Exception {
        working();String id=upload(UUID.randomUUID().toString(),"synthetic.pdf").get("credentialId").asText();
        for(int index=0;index<22;index++){
            policy.put("gcare.credential.scanner.policy-version",index==21?"synthetic-v2":"synthetic-v1");
            kr.gcare.persistence.credential.CredentialInspection attempt=inspectionTransactions.begin(user,id,UUID.randomUUID().toString(),0);
            inspectionTransactions.finish(user,attempt.getInspectionId(),null,"CREDENTIAL_SCANNER_UNAVAILABLE");
        }
        String base="/api/caregiver/credentials/versions/"+id+"/inspections";
        JsonNode second=json.readTree(mvc.perform(get(base+"?page=1&size=20").with(authentication(user)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(22,second.get("total").asInt());assertEquals(2,second.get("items").size());
        JsonNode filtered=json.readTree(mvc.perform(get(base+"?q=v2&outcome=SCANNER_UNAVAILABLE&size=1&sort=startedAt,asc").with(authentication(user)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1,filtered.get("total").asInt());assertEquals("synthetic-v2",filtered.get("items").get(0).get("policyVersion").asText());
        mvc.perform(get("/caregiver/credentials/versions/"+id+"/inspections").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("data-inspection-history")));
        mvc.perform(get(base+"?sort=checksum,asc").with(authentication(user))).andExpect(status().isBadRequest());
        mvc.perform(get(base+"?q=%25").with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("\"total\":0")));
        mvc.perform(get(base+"?outcome=UNVERIFIED").with(authentication(user))).andExpect(status().isBadRequest());
        Authentication other=member("foreign-history","Test",MemberRole.CAREGIVER);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        mvc.perform(get(base).with(authentication(other))).andExpect(status().isNotFound());
        mvc.perform(get("/caregiver/credentials/versions/"+id+"/inspections").with(authentication(other)))
            .andExpect(status().isNotFound()).andExpect(content().string(not(containsString("synthetic.pdf"))));
    }
    @Test public void decodableImagesUploadEncryptedQuarantineAndFailuresCreateNothing()throws Exception {
        working();policy.put("gcare.credential.allowed-formats","PNG,JPEG");policy.put("gcare.credential.image-max-pixels","4");
        long before=jdbc.queryForObject("select count(*) from gcare_credential_doc",Long.class);
        for(String format:new String[]{"png","jpeg"}){
            byte[] bytes=kr.gcare.support.TestImages.bytes(format,2,2);
            JsonNode saved=json.readTree(mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","synthetic."+format,"image/"+format,bytes)).with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",UUID.randomUUID().toString()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
            assertEquals("QUARANTINED",saved.get("scanStatus").asText());assertEquals("image/"+format,saved.get("mediaType").asText());assertEquals(bytes.length,saved.get("byteSize").asInt());
        }
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","bad.png","image/png",new byte[]{(byte)137,80,78,71,13,10,26,10,0})).with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",UUID.randomUUID().toString())).andExpect(status().isBadRequest());
        policy.put("gcare.credential.image-max-pixels","3");
        mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","large.png","image/png",kr.gcare.support.TestImages.bytes("png",2,2))).with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",UUID.randomUUID().toString())).andExpect(status().isPayloadTooLarge());
        assertEquals(before+2,jdbc.queryForObject("select count(*) from gcare_credential_doc",Long.class).longValue());
        JsonNode visible=json.readTree(mvc.perform(get("/api/caregiver/credentials/form-policy").with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());assertEquals(3,visible.get("maxImagePixels").asInt());
    }
    @Test public void currentImagePolicyRejectsInspectionBeforeScannerAndRecordsValidationFailure()throws Exception {
        working();policy.put("gcare.credential.allowed-formats","PNG");policy.put("gcare.credential.image-max-pixels","4");
        JsonNode saved=json.readTree(mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions").file(new org.springframework.mock.web.MockMultipartFile("file","synthetic.png","image/png",kr.gcare.support.TestImages.bytes("png",2,2))).with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",UUID.randomUUID().toString())).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String id=saved.get("credentialId").asText();policy.put("gcare.credential.image-max-pixels","3");
        try(java.net.ServerSocket server=new java.net.ServerSocket(0,1,java.net.InetAddress.getByName("127.0.0.1"))){
            server.setSoTimeout(100);policy.put("gcare.credential.scanner.provider","CLAMAV");policy.put("gcare.credential.scanner.host","127.0.0.1");policy.put("gcare.credential.scanner.port",String.valueOf(server.getLocalPort()));policy.put("gcare.credential.scanner.transport","LOOPBACK_TCP");policy.put("gcare.credential.scanner.timeout-ms","1000");policy.put("gcare.credential.scanner.policy-version","synthetic-image-v1");
            JsonNode result=json.readTree(mvc.perform(post("/api/caregiver/credentials/versions/"+id+"/inspections").with(authentication(user)).with(csrf().asHeader()).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content("{\"expectedRevision\":0}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertEquals("FILE_VALIDATION_FAILED",result.get("outcome").asText());assertEquals("CREDENTIAL_IMAGE_TOO_LARGE",result.get("failureCode").asText());assertThrows(java.net.SocketTimeoutException.class,()->server.accept());
            mvc.perform(get("/api/caregiver/credentials/versions/"+id+"/inspections").with(authentication(user)).param("outcome","FILE_VALIDATION_FAILED")).andExpect(status().isOk()).andExpect(content().string(containsString("\"total\":1")));
            assertEquals("QUARANTINED",jdbc.queryForObject("select scan_status from gcare_credential_doc where credential_id=?",String.class,id));
        }
    }

    // ---- ICARE-59 image derivatives ----
    @Autowired private kr.gcare.service.CredentialImageDerivatives derivatives;
    private byte[] photo(String format,int w,int h) throws Exception {
        java.awt.image.BufferedImage image=new java.awt.image.BufferedImage(w,h,java.awt.image.BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)image.setRGB(x,y,((x*255/w)<<16)|((y*255/h)<<8));
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,format,out);return out.toByteArray();
    }
    private String uploadImage(byte[] bytes,String format) throws Exception {
        working();policy.put("gcare.credential.allowed-formats","PDF,PNG,JPEG");policy.put("gcare.credential.image-max-pixels","1000000");policy.put("gcare.credential.max-bytes","1000000");
        return json.readTree(mvc.perform(fileUpload("/api/caregiver/credentials/QUALIFICATION/versions")
            .file(new org.springframework.mock.web.MockMultipartFile("file","scan."+("jpeg".equals(format)?"jpg":format),"image/"+format,bytes))
            .with(authentication(user)).with(csrf()).header("Idempotency-Key",UUID.randomUUID().toString()))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("credentialId").asText();
    }
    private void markClean(String id){jdbc.update("update gcare_credential_doc set scan_status=? where credential_id=?","CLEAN",id);}
    @Test public void ownerGetsThumbnailAndDisplayVariantsOfCleanImageWhileOriginalStaysDefault() throws Exception {
        byte[] original=photo("jpeg",1000,500);String id=uploadImage(original,"jpeg");String uri="/api/caregiver/credentials/versions/"+id+"/content";
        mvc.perform(get(uri).param("variant","thumbnail").with(authentication(user))).andExpect(status().isLocked());
        markClean(id);
        MvcResult thumb=mvc.perform(get(uri).param("variant","thumbnail").with(authentication(user))).andExpect(status().isOk())
            .andExpect(header().string("Content-Type",startsWith("image/jpeg"))).andExpect(header().string("Cache-Control","no-store")).andReturn();
        java.awt.image.BufferedImage t=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(thumb.getResponse().getContentAsByteArray()));
        assertEquals(320,t.getWidth());assertEquals(160,t.getHeight());
        MvcResult display=mvc.perform(get(uri).param("variant","display").with(authentication(user))).andExpect(status().isOk()).andReturn();
        assertEquals(1000,javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(display.getResponse().getContentAsByteArray())).getWidth());
        assertArrayEquals(original,mvc.perform(get(uri).with(authentication(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertEquals(Integer.valueOf(2),jdbc.queryForObject("select count(*) from gcare_image_derivative where owner_ref=?",Integer.class,id));
        byte[] stored=jdbc.queryForObject("select content_enc from gcare_image_derivative where owner_ref=? and variant='THUMBNAIL'",byte[].class,id);
        assertFalse(java.util.Arrays.equals(stored,thumb.getResponse().getContentAsByteArray()));
        assertEquals(thumb.getResponse().getContentAsByteArray().length,jdbc.queryForObject("select byte_size from gcare_image_derivative where owner_ref=? and variant='THUMBNAIL'",Integer.class,id).intValue());
        mvc.perform(get(uri).param("variant","huge").with(authentication(user))).andExpect(status().isBadRequest());
        Authentication other=member("foreign-thumb","Test",MemberRole.CAREGIVER);consents.changeOwn(other,"terms",1,ConsentState.AGREED,-1L);
        mvc.perform(get(uri).param("variant","thumbnail").with(authentication(other))).andExpect(status().isNotFound());
        mvc.perform(get(uri).param("variant","thumbnail").with(authentication(member("reviewer","Test",MemberRole.ADMIN)))).andExpect(status().isForbidden());
        jdbc.update("update gcare_credential_doc set scan_status=? where credential_id=?","REJECTED",id);
        mvc.perform(get(uri).param("variant","thumbnail").with(authentication(user))).andExpect(status().isLocked());
        markClean(id);policy.put("gcare.credential.deletion-mode","ARCHIVE");
        mvc.perform(delete("/api/caregiver/credentials/versions/"+id).with(authentication(user)).with(csrf().asHeader()).header("If-Match","\"0\"")).andExpect(status().isNoContent());
        mvc.perform(get(uri).param("variant","thumbnail").with(authentication(user))).andExpect(status().isLocked());
    }
    @Test public void pdfHasNoDerivativesAndCorruptedDerivativeFailsIntegrity() throws Exception {
        String id=uploadImage(photo("png",50,50),"png");markClean(id);
        String pdf=upload(UUID.randomUUID().toString(),"synthetic.pdf").get("credentialId").asText();markClean(pdf);
        mvc.perform(get("/api/caregiver/credentials/versions/"+pdf+"/content").param("variant","thumbnail").with(authentication(user)))
            .andExpect(status().isNotFound()).andExpect(content().string(containsString("CREDENTIAL_DERIVATIVE_NOT_APPLICABLE")));
        String uri="/api/caregiver/credentials/versions/"+id+"/content";
        mvc.perform(get(uri).param("variant","thumbnail").with(authentication(user))).andExpect(status().isOk());
        jdbc.update("update gcare_image_derivative set content_checksum=? where owner_ref=? and variant='THUMBNAIL'","0000000000000000000000000000000000000000000000000000000000000000",id);
        mvc.perform(get(uri).param("variant","thumbnail").with(authentication(user))).andExpect(status().isServiceUnavailable());
    }
    @Test public void derivativeFailureLeavesOriginalDownloadableAndStoresNothing() throws Exception {
        String id=uploadImage(photo("jpeg",20,20),"jpeg");markClean(id);
        policy.put("gcare.image.jpeg-quality","9");
        mvc.perform(get("/api/caregiver/credentials/versions/"+id+"/content").param("variant","thumbnail").with(authentication(user)))
            .andExpect(status().isNotFound()).andExpect(content().string(containsString("CREDENTIAL_DERIVATIVE_UNAVAILABLE")));
        mvc.perform(get("/api/caregiver/credentials/versions/"+id+"/content").with(authentication(user))).andExpect(status().isOk());
        assertEquals(Integer.valueOf(0),jdbc.queryForObject("select count(*) from gcare_image_derivative",Integer.class));
    }
    @Test public void concurrentGenerationCreatesExactlyOneDerivativePerVariant() throws Exception {
        String id=uploadImage(photo("png",900,600),"png");markClean(id);
        java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(6);
        try{
            List<java.util.concurrent.Future<Boolean>> runs=new ArrayList<>();
            java.util.concurrent.CountDownLatch go=new java.util.concurrent.CountDownLatch(1);
            for(int i=0;i<6;i++)runs.add(pool.submit(()->{go.await();return derivatives.ensure(id);}));
            go.countDown();for(java.util.concurrent.Future<Boolean> run:runs)assertTrue(run.get(30,java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(derivatives.ensure(id));
        } finally {pool.shutdownNow();}
        assertEquals(Integer.valueOf(2),jdbc.queryForObject("select count(*) from gcare_image_derivative where owner_ref=?",Integer.class,id));
    }
    @Test public void derivativesAreCreatedWhenInspectionReleasesQuarantine() throws Exception {
        byte[] original=photo("png",640,480);String id=uploadImage(original,"png");
        inspectionRoundTrip("stream: OK\0","AV_PASSED","CLEAN",1,id,original);
        assertEquals(Integer.valueOf(2),jdbc.queryForObject("select count(*) from gcare_image_derivative where owner_ref=?",Integer.class,id));
    }
    @Test public void malwareRejectedImageGetsNoDerivatives() throws Exception {
        byte[] original=photo("png",64,48);String id=uploadImage(original,"png");
        inspectionRoundTrip("stream: Synthetic-Signature FOUND\0","MALWARE_FOUND","REJECTED",1,id,original);
        assertEquals(Integer.valueOf(0),jdbc.queryForObject("select count(*) from gcare_image_derivative",Integer.class));
        assertFalse(derivatives.ensure(id));
    }
    @Test public void adminReadsVariantOnlyThroughMatchingSubmission() throws Exception {
        String id=uploadImage(photo("jpeg",800,400),"jpeg");markClean(id);
        policy.put("gcare.profile.required-fields","NONE");policy.put("gcare.profile.submission-policy-version","synthetic-v1");
        JsonNode profile=json.readTree(mvc.perform(get("/api/caregiver/profile").with(authentication(user))).andReturn().getResponse().getContentAsString());
        String submission=json.readTree(mvc.perform(post("/api/caregiver/profile/submissions").with(authentication(user)).with(csrf().asHeader())
            .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
            .content("{\"expectedRevision\":"+profile.get("revision").asLong()+"}")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("submissionId").asText();
        Authentication admin=member("reviewer","Test",MemberRole.ADMIN);
        String uri="/api/admin/profile-submissions/"+submission+"/credentials/"+id+"/content";
        MvcResult thumb=mvc.perform(get(uri).param("variant","thumbnail").with(authentication(admin))).andExpect(status().isOk()).andReturn();
        assertEquals(320,javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(thumb.getResponse().getContentAsByteArray())).getWidth());
        mvc.perform(get(uri).param("variant","thumbnail").with(authentication(user))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/profile-submissions/"+UUID.randomUUID()+"/credentials/"+id+"/content").param("variant","thumbnail").with(authentication(admin))).andExpect(status().isNotFound());
    }
}

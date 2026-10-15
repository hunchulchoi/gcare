package kr.gcare.service;

import java.util.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import kr.gcare.persistence.profile.*;
import kr.gcare.persistence.credential.*;
import kr.gcare.security.*;
import kr.gcare.persistence.worknote.WorkNoteSubjectType;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class CaregiverProfileService {
    private final CaregiverProfileRepository repository;
    private final ConsentService consents;
    private final AccessPolicy access;
    private final SensitiveFieldCipher cipher;
    private final Environment environment;
    private final CredentialRepository credentials;
    private final WorkNoteService notes;
    private final ObjectMapper json=new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    public CaregiverProfileService(CaregiverProfileRepository repository,ConsentService consents,AccessPolicy access,
            SensitiveFieldCipher cipher,Environment environment,CredentialRepository credentials,WorkNoteService notes) {
        this.repository=repository;this.consents=consents;this.access=access;this.cipher=cipher;this.environment=environment;
        this.credentials=credentials;this.notes=notes;
    }
    public Map<String,Object> own(Authentication auth) {
        String owner=owner(auth);consents.requireRequiredConsents(auth);return view(repository.find(owner,false));
    }
    public Map<String,Object> formPolicy(Authentication auth) {
        String owner=owner(auth);consents.requireRequiredConsents(auth);List<String> required=requiredFields();
        boolean blocked=credentials.hasUnreadySelection(owner);
        boolean consentMissing=false;
        if(!credentials.selectedReferences(owner).isEmpty()) {
            try { requireCredentialConsent(auth); }
            catch(CaregiverProfileFailure|ConsentFailure ignored) { consentMissing=true; }
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("submissionAvailable",required!=null&&policyVersion()!=null&&!blocked&&!consentMissing);
        result.put("credentialsBlocked",blocked);
        result.put("credentialsConsentMissing",consentMissing);
        result.put("requiredFields",required==null?Collections.emptyList():required);
        result.put("clearAvailable","CLEAR_WORKING".equals(environment.getProperty("gcare.profile.deletion-mode")));return result;
    }
    @Transactional public Map<String,Object> submit(Authentication auth,String key,ProfileSubmissionInput input) {
        String owner=owner(auth);consents.requireRequiredConsents(auth);uuid(key);
        if(input==null||input.expectedRevision==null||input.expectedRevision<0)throw new CaregiverProfileFailure(400,"INVALID_PROFILE_REVISION");
        if(!notes.validDraft(input.note))throw new CaregiverProfileFailure(400,"INVALID_PROFILE_SUBMISSION_NOTE");
        CaregiverProfileWorking working=repository.find(owner,true);
        CaregiverProfileRevision replay=repository.request(owner,key);
        if(replay!=null) {
            if(replay.getSourceRevision()!=input.expectedRevision
                    ||!notes.matchesLinked(WorkNoteSubjectType.PROFILE_SUBMISSION,replay.getSubmissionId(),replay.getSubmissionId(),input.note))throw new CaregiverProfileFailure(409,"PROFILE_SUBMISSION_KEY_CONFLICT");
            return submissionResult(replay);
        }
        if(working==null||working.getPayload()==null)throw new CaregiverProfileFailure(404,"PROFILE_NOT_FOUND");
        if(input.expectedRevision.longValue()!=working.getRevision().longValue())throw new CaregiverProfileFailure(409,"PROFILE_REVISION_CONFLICT");
        CaregiverProfileRevision existing=repository.source(owner,working.getRevision());
        if(existing!=null)throw new CaregiverProfileFailure(409,"PROFILE_ALREADY_SUBMITTED");
        Set<CredentialDoc> selected=credentials.selectedReferences(owner);
        if(!selected.isEmpty())requireCredentialConsent(auth);
        if(credentials.hasUnreadySelection(owner))throw new CaregiverProfileFailure(423,"PROFILE_CREDENTIAL_NOT_READY");
        List<String> required=requiredFields();String policy=policyVersion();
        if(required==null||policy==null)throw new CaregiverProfileFailure(503,"PROFILE_SUBMISSION_POLICY_UNAVAILABLE");
        String content=plaintext(working);Map<String,Object> fields=readPayload(content);
        for(String field:required) {
            Object value=fields.get(field);
            if(value==null||value instanceof String&&((String)value).trim().isEmpty()
                    ||value instanceof Collection&&((Collection<?>)value).isEmpty())
                throw new CaregiverProfileFailure(400,"REQUIRED_PROFILE_FIELD_MISSING");
        }
        String id=UUID.randomUUID().toString();
        byte[] encrypted=cipher.encrypt(content,id,owner,"submittedProfilePayload");
        CaregiverProfileRevision submission=new CaregiverProfileRevision(id,working,repository.nextNumber(owner),key,policy,
            required.isEmpty()?"NONE":String.join(",",required),encrypted,selected);
        repository.insert(submission);repository.flush();
        notes.appendLinked(owner,"CAREGIVER",WorkNoteSubjectType.PROFILE_SUBMISSION,id,ProfileSubmissionNoteSubjects.caseKey(id),"PROFILE_SUBMITTED",id,input.note);
        return submissionResult(submission);
    }
    public Map<String,Object> submissions(Authentication auth,int page,int size) {
        return submissions(auth,page,size,"","",null,"submissionNo,desc");
    }
    public Map<String,Object> submissions(Authentication auth,int page,int size,String query,String policyVersion,Long sourceRevision,String sort) {
        String owner=owner(auth);consents.requireRequiredConsents(auth);
        if(page<0||page>1000000||size<1||size>100)throw new CaregiverProfileFailure(400,"INVALID_PROFILE_PAGE");
        ProfileSubmissionSearch search;
        try { search=new ProfileSubmissionSearch(query,policyVersion,sourceRevision,sort); }
        catch(IllegalArgumentException failure) { throw new CaregiverProfileFailure(400,"INVALID_PROFILE_SEARCH"); }
        List<Map<String,Object>> items=new ArrayList<>();
        for(CaregiverProfileRevision s:repository.history(owner,search,page,size))items.add(submissionView(s,false));
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(owner,search));
        result.put("page",page);result.put("size",size);return result;
    }
    public Map<String,Object> submission(Authentication auth,String id) {
        String owner=owner(auth);consents.requireRequiredConsents(auth);uuid(id);
        CaregiverProfileRevision submission=repository.submission(owner,id);
        if(submission==null)throw new CaregiverProfileFailure(404,"PROFILE_SUBMISSION_NOT_FOUND");return submissionView(submission,true);
    }
    public Map<String,Object> adminSubmissions(Authentication auth,int page,int size,String query,String memberId,
            String policyVersion,String submittedFrom,String submittedBefore,String sort) {
        requireAdmin(auth);
        if(page<0||page>1000000||size<1||size>100)throw new CaregiverProfileFailure(400,"INVALID_PROFILE_PAGE");
        AdminSubmissionSearch search;
        try { search=new AdminSubmissionSearch(query,memberId,policyVersion,submittedFrom,submittedBefore,sort); }
        catch(IllegalArgumentException failure) { throw new CaregiverProfileFailure(400,"INVALID_PROFILE_SEARCH"); }
        List<Map<String,Object>> items=new ArrayList<>();
        String[] names={"submissionId","memberId","submissionNo","sourceRevision","policyVersion","submittedAt"};
        for(Object[] row:repository.administrativeHistory(search,page,size)) {
            Map<String,Object> item=new LinkedHashMap<>();for(int i=0;i<names.length;i++)item.put(names[i],row[i]);
            item.put("submissionStatus","SUBMITTED");items.add(item);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.administrativeCount(search));
        result.put("page",page);result.put("size",size);return result;
    }
    public Map<String,Object> adminSubmission(Authentication auth,String id) {
        requireAdmin(auth);uuid(id);
        CaregiverProfileRevision submission=repository.administrativeSubmission(id);
        if(submission==null)throw new CaregiverProfileFailure(404,"PROFILE_SUBMISSION_NOT_FOUND");
        Map<String,Object> result=submissionView(submission,true);result.put("memberId",submission.getMemberId());
        List<Map<String,Object>> files=new ArrayList<>();
        String[] names={"credentialId","documentType","documentVersion","filename","mediaType","byteSize","scanStatus","archivedAt"};
        for(Object[] row:credentials.submittedMetadata(submission.getMemberId(),id)) {
            Map<String,Object> file=new LinkedHashMap<>();for(int i=0;i<names.length;i++)file.put(names[i],row[i]);
            file.put("filename",cipher.decrypt((byte[])row[3],(String)row[0],submission.getMemberId(),"credentialFilename"));files.add(file);
        }
        if(files.size()!=((List<?>)result.get("credentialIds")).size())
            throw new CaregiverProfileFailure(503,"PROFILE_CREDENTIAL_REFERENCE_INVALID");
        result.put("credentials",files);return result;
    }
    private void requireAdmin(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN"))throw new CaregiverProfileFailure(403,"ACCESS_DENIED");
    }
    private Map<String,Object> submissionView(CaregiverProfileRevision submission,boolean detail) {
        Map<String,Object> result=detail?readPayload(cipher.decrypt(submission.getPayload(),submission.getSubmissionId(),
            submission.getMemberId(),"submittedProfilePayload")):new LinkedHashMap<>();
        result.put("submissionId",submission.getSubmissionId());result.put("submissionNo",submission.getSubmissionNo());
        result.put("sourceRevision",submission.getSourceRevision());result.put("submittedAt",submission.getSubmittedAt());
        result.put("submissionStatus","SUBMITTED");result.put("policyVersion",submission.getPolicyVersion());
        if(detail)result.put("credentialIds",credentials.submittedIds(submission.getMemberId(),submission.getSubmissionId()));
        result.put("requiredFields","NONE".equals(submission.getRequiredFields())?Collections.emptyList():Arrays.asList(submission.getRequiredFields().split(",")));
        return result;
    }
    private Map<String,Object> submissionResult(CaregiverProfileRevision submission) {
        Map<String,Object> result=submissionView(submission,false);
        result.put("credentialIds",credentials.submittedIds(submission.getMemberId(),submission.getSubmissionId()));return result;
    }
    private Map<String,Object> readPayload(String content) {
        try { return json.readValue(content,Map.class); }
        catch(java.io.IOException failure) { throw new CaregiverProfileFailure(503,"PROFILE_STORAGE_UNAVAILABLE"); }
    }
    private List<String> requiredFields() {
        String value=environment.getProperty("gcare.profile.required-fields");
        if(value==null||value.trim().isEmpty())return null;if("NONE".equals(value))return Collections.emptyList();
        List<String> fields=Arrays.asList("gender","birthYearMonth","qualifications","experiences","availableAgeBands","careTypes",
            "regionCodes","activityTime","desiredHourlyRate","emergencyCareAvailable","selfIntroduction");
        List<String> result=new ArrayList<>();
        for(String field:value.split(",",-1)) { String name=field.trim();if(!fields.contains(name))return null;if(!result.contains(name))result.add(name); }
        return result;
    }
    private String policyVersion() {
        String value=environment.getProperty("gcare.profile.submission-policy-version");
        return value!=null&&value.matches("[A-Za-z0-9_-]{1,64}")?value:null;
    }
    private void uuid(String value) {
        if(value==null||!value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new CaregiverProfileFailure(400,"INVALID_PROFILE_IDENTIFIER");
    }
    @Transactional public Map<String,Object> replace(Authentication auth,CaregiverProfileInput input) {
        String owner=owner(auth);consents.requireRequiredConsents(auth);validate(input);
        String serialized=serialize(input);CaregiverProfileWorking working=repository.find(owner,true);
        long actual=working==null?-1:working.getRevision();
        if(working!=null&&working.getPayload()!=null&&(input.expectedRevision==actual||input.expectedRevision==actual-1)
                &&serialized.equals(plaintext(working)))return view(working);
        if(input.expectedRevision!=actual)throw new CaregiverProfileFailure(409,"PROFILE_REVISION_CONFLICT");
        boolean initial=working==null;
        if(initial)working=new CaregiverProfileWorking(owner);
        working.replace(cipher.encrypt(serialized,working.getProfileId(),owner,"profilePayload"));
        if(initial)repository.insert(working);
        repository.flush();return view(working);
    }
    @Transactional public void clear(Authentication auth,long revision) {
        String owner=owner(auth);consents.requireRequiredConsents(auth);
        CaregiverProfileWorking working=repository.find(owner,true);
        if(working==null)throw new CaregiverProfileFailure(404,"PROFILE_NOT_FOUND");
        long actual=working.getRevision();
        if(working.getPayload()==null&&(revision==actual||revision==actual-1))return;
        if(revision!=actual)throw new CaregiverProfileFailure(412,"PROFILE_REVISION_CONFLICT");
        if(!"CLEAR_WORKING".equals(environment.getProperty("gcare.profile.deletion-mode")))
            throw new CaregiverProfileFailure(503,"PROFILE_DELETION_POLICY_UNAVAILABLE");
        boolean evidenceChanged=false;
        for(CredentialSelection selection:credentials.selections(owner))if(selection.getCredentialId()!=null){selection.select(null);evidenceChanged=true;}
        if(evidenceChanged)working.evidenceChanged();
        working.replace(null);repository.flush();
    }
    private String owner(Authentication auth) {
        if(!access.hasRole(auth,"CAREGIVER"))throw new CaregiverProfileFailure(403,"ACCESS_DENIED");
        String id=((MemberPrincipal)auth.getPrincipal()).getMemberId();
        if(id.length()>255)throw new CaregiverProfileFailure(400,"INVALID_MEMBER_ID");return id;
    }
    private void requireCredentialConsent(Authentication auth) {
        String code=environment.getProperty("gcare.consent.credential-item-code");
        if(code==null||!code.matches("[A-Za-z0-9_-]{1,64}"))throw new CaregiverProfileFailure(503,"PROFILE_CREDENTIAL_CONSENT_POLICY_UNAVAILABLE");
        try { if(!Boolean.TRUE.equals(consents.ownConsent(auth,code).get("satisfied")))throw new CaregiverProfileFailure(403,"PROFILE_CREDENTIAL_CONSENT_REQUIRED"); }
        catch(ConsentFailure failure) { if(failure.getStatus()==404)throw new CaregiverProfileFailure(503,"PROFILE_CREDENTIAL_CONSENT_POLICY_UNAVAILABLE");throw failure; }
    }
    private String plaintext(CaregiverProfileWorking working) {
        return cipher.decrypt(working.getPayload(),working.getProfileId(),working.getMemberId(),"profilePayload");
    }
    private Map<String,Object> view(CaregiverProfileWorking working) {
        Map<String,Object> result=new LinkedHashMap<>();
        if(working!=null&&working.getPayload()!=null) {
            result.putAll(readPayload(plaintext(working)));
        }
        result.put("exists",working!=null&&working.getPayload()!=null);result.put("writeStatus","DRAFT");
        result.put("revision",working==null?-1L:working.getRevision());
        if(working!=null&&working.getPayload()!=null&&repository.source(working.getMemberId(),working.getRevision())!=null)
            result.put("writeStatus","SUBMITTED");
        result.put("updatedAt",working==null?null:working.getUpdatedAt());return result;
    }
    private String serialize(CaregiverProfileInput i) {
        Map<String,Object> data=new LinkedHashMap<>();data.put("gender",i.gender);data.put("birthYearMonth",i.birthYearMonth);
        data.put("qualifications",i.qualifications);data.put("experiences",i.experiences);data.put("availableAgeBands",i.availableAgeBands);
        data.put("careTypes",i.careTypes);data.put("regionCodes",i.regionCodes);data.put("activityTime",i.activityTime);
        data.put("desiredHourlyRate",i.desiredHourlyRate==null?null:i.desiredHourlyRate.stripTrailingZeros());
        data.put("emergencyCareAvailable",i.emergencyCareAvailable);data.put("selfIntroduction",i.selfIntroduction);
        try { String result=json.writeValueAsString(data);
            if(result.getBytes(StandardCharsets.UTF_8).length>32768)throw new CaregiverProfileFailure(400,"PROFILE_TOO_LARGE");return result;
        } catch(java.io.IOException failure) { throw new CaregiverProfileFailure(400,"INVALID_PROFILE_INPUT"); }
    }
    private void text(String value,int max) {
        if(value!=null&&(value.length()>max||!StandardCharsets.UTF_8.newEncoder().canEncode(value)))
            throw new CaregiverProfileFailure(400,"INVALID_PROFILE_TEXT");
    }
    private void values(List<String> values) {
        if(values==null||values.size()>50||new HashSet<>(values).size()!=values.size())throw new CaregiverProfileFailure(400,"INVALID_PROFILE_LIST");
        for(String value:values){text(value,256);if(value==null||value.trim().isEmpty())throw new CaregiverProfileFailure(400,"INVALID_PROFILE_LIST");}
    }
    private void validate(CaregiverProfileInput i) {
        if(i==null||i.expectedRevision==null||i.expectedRevision < -1)throw new CaregiverProfileFailure(400,"INVALID_PROFILE_REVISION");
        text(i.gender,16);text(i.activityTime,512);text(i.selfIntroduction,4000);
        if(i.birthYearMonth!=null&&!i.birthYearMonth.matches("(?!0000)[0-9]{4}-(0[1-9]|1[0-2])"))
            throw new CaregiverProfileFailure(400,"INVALID_PROFILE_BIRTH_YEAR_MONTH");
        values(i.qualifications);values(i.experiences);values(i.availableAgeBands);values(i.careTypes);values(i.regionCodes);
        if(i.desiredHourlyRate!=null&&(i.desiredHourlyRate.signum()<0||i.desiredHourlyRate.compareTo(new BigDecimal("999999999.99"))>0
                ||i.desiredHourlyRate.stripTrailingZeros().scale()>2))throw new CaregiverProfileFailure(400,"INVALID_PROFILE_HOURLY_RATE");
    }
}

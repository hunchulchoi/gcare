package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.credential.*;
import kr.gcare.persistence.profile.*;
import kr.gcare.security.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.core.Authentication;
import org.springframework.core.env.Environment;

@Service @Transactional
public class CredentialInspectionTransactions {
 private final CredentialService credentials;private final CredentialRepository files;private final CredentialInspectionRepository attempts;
 private final CaregiverProfileRepository profiles;private final Environment environment;
 public CredentialInspectionTransactions(CredentialService credentials,CredentialRepository files,CredentialInspectionRepository attempts,CaregiverProfileRepository profiles,Environment environment){this.credentials=credentials;this.files=files;this.attempts=attempts;this.profiles=profiles;this.environment=environment;}
 public CredentialInspection begin(Authentication auth,String id,String key,long expected) {
  credentials.detail(auth,id);String owner=((MemberPrincipal)auth.getPrincipal()).getMemberId();profiles.find(owner,true);
  if(key==null||!key.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")||expected<0)throw new CredentialFailure(400,"INVALID_CREDENTIAL_INSPECTION_REQUEST");
  CredentialInspection previous=attempts.request(owner,key);
  if(previous!=null){if(!id.equals(previous.getCredentialId())||expected!=previous.getSourceRevision())throw new CredentialFailure(409,"CREDENTIAL_INSPECTION_KEY_CONFLICT");if(!previous.isComplete())throw new CredentialFailure(409,"CREDENTIAL_INSPECTION_PENDING");return previous;}
  CredentialDoc document=files.owned(owner,id);if(document.isArchived())throw new CredentialFailure(423,"CREDENTIAL_ARCHIVED");
  if(document.getRevision()!=expected)throw new CredentialFailure(409,"CREDENTIAL_REVISION_CONFLICT");
  String policy=environment.getProperty("gcare.credential.scanner.policy-version");if(policy==null||!policy.matches("[A-Za-z0-9_-]{1,64}"))throw new CredentialFailure(503,"CREDENTIAL_SCANNER_POLICY_UNAVAILABLE");
  CredentialInspection value=new CredentialInspection(owner,document,key,policy);attempts.insert(value);return value;
 }
 public Map<String,Object> finish(Authentication auth,String attemptId,CredentialInspectionProbe.Result result,String error) {
  String owner=((MemberPrincipal)auth.getPrincipal()).getMemberId();CaregiverProfileWorking working=profiles.find(owner,true);
  CredentialInspection attempt=attempts.owned(owner,attemptId);if(attempt==null)throw new CredentialFailure(404,"CREDENTIAL_INSPECTION_NOT_FOUND");
  if(attempt.isComplete())return view(attempt);
  String outcome=null;
  if(!credentials.mayRecordInspection(auth)){outcome="AUTHORIZATION_CHANGED";error="CREDENTIAL_ACCESS_CHANGED";}
  CredentialDoc document=outcome==null?files.owned(owner,attempt.getCredentialId()):null;
  if(outcome==null&&(document==null||document.isArchived()||document.getRevision()!=attempt.getSourceRevision()||!document.getChecksum().equals(attempt.getChecksum())))outcome="OUTDATED";
  if(outcome==null&&!attempt.getPolicyVersion().equals(environment.getProperty("gcare.credential.scanner.policy-version")))outcome="POLICY_CHANGED";
  if(outcome==null&&result!=null&&(!result.credentialId.equals(attempt.getCredentialId())||result.sourceRevision!=attempt.getSourceRevision()||!result.contentChecksum.equals(attempt.getChecksum())))outcome="OUTDATED";
  if(outcome==null){
   if(result==null){
    if("CREDENTIAL_INTEGRITY_FAILURE".equals(error))outcome="INTEGRITY_FAILED";
    else if(Arrays.asList("INVALID_CREDENTIAL_IMAGE","CREDENTIAL_IMAGE_TOO_LARGE","INVALID_CREDENTIAL_FORMAT","INVALID_CREDENTIAL_FILENAME","EMPTY_CREDENTIAL_FILE","CREDENTIAL_FILE_TOO_LARGE").contains(error))outcome="FILE_VALIDATION_FAILED";
    else outcome="SCANNER_UNAVAILABLE";
   }
   else if(result.outcome==ClamavScanner.Outcome.MALWARE_FOUND){
    outcome="MALWARE_FOUND";document.rejectMalware();
    CredentialSelection selected=files.selection(owner,document.getDocumentType());
    if(selected!=null&&document.getCredentialId().equals(selected.getCredentialId()))working.evidenceChanged();
   }
   else outcome="AV_PASSED";
  }
  attempt.complete(outcome,error);attempts.flush();return view(attempt);
 }
 @Transactional(readOnly=true) public Map<String,Object> history(Authentication auth,String doc,int page,int size) {
  return history(auth,doc,page,size,"","","","startedAt,desc");
 }
 @Transactional(readOnly=true) public Map<String,Object> history(Authentication auth,String doc,int page,int size,String q,String outcome,String policyVersion,String sort) {
  credentials.detail(auth,doc);String owner=((MemberPrincipal)auth.getPrincipal()).getMemberId();
  if(page<0||page>1000000||size<1||size>100)throw new CredentialFailure(400,"INVALID_CREDENTIAL_PAGE");
  InspectionSearch search;try{search=new InspectionSearch(q,outcome,policyVersion,sort);}catch(IllegalArgumentException failure){throw new CredentialFailure(400,"INVALID_INSPECTION_SEARCH");}
  List<Map<String,Object>> items=new ArrayList<>();for(CredentialInspection value:attempts.list(owner,doc,page,size,search))items.add(view(value));
  Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",attempts.count(owner,doc,search));result.put("page",page);result.put("size",size);return result;
 }
 public Map<String,Object> view(CredentialInspection value){Map<String,Object> result=new LinkedHashMap<>();result.put("inspectionId",value.getInspectionId());result.put("credentialId",value.getCredentialId());result.put("sourceRevision",value.getSourceRevision());result.put("policyVersion",value.getPolicyVersion());result.put("outcome",value.getOutcome());result.put("failureCode",value.getFailureCode());result.put("startedAt",value.getStartedAt());result.put("finishedAt",value.getFinishedAt());return result;}
}

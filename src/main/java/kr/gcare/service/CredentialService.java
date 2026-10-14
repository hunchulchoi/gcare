package kr.gcare.service;

import java.util.*;
import java.io.*;
import java.security.*;
import kr.gcare.persistence.credential.*;
import kr.gcare.persistence.profile.*;
import kr.gcare.security.*;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service @Transactional(readOnly=true)
public class CredentialService {
 private final CredentialRepository repository;private final CaregiverProfileRepository profiles;private final ConsentService consents;
 private final AccessPolicy access;private final SensitiveFieldCipher cipher;private final CredentialFileValidation files;private final Environment environment;
 private final ClamavScanner scanner;
 public CredentialService(CredentialRepository repository,CaregiverProfileRepository profiles,ConsentService consents,AccessPolicy access,
   SensitiveFieldCipher cipher,CredentialFileValidation files,Environment environment,ClamavScanner scanner) {
  this.repository=repository;this.profiles=profiles;this.consents=consents;this.access=access;this.cipher=cipher;this.files=files;this.environment=environment;
  this.scanner=scanner;
 }
 public Map<String,Object> formPolicy(Authentication auth){
  String owner=owner(auth);consent(auth);Map<String,Object> result=new LinkedHashMap<>();
  CaregiverProfileWorking working=profiles.find(owner,false);boolean available=working!=null&&working.getPayload()!=null;
  result.put("workingAvailable",available);result.put("uploadAvailable",false);result.put("documentTypes",Collections.emptyList());result.put("formats",Collections.emptyList());result.put("maxBytes",null);result.put("maxImagePixels",null);
  try {Set<String> types=approvedTypes();result.put("documentTypes",new ArrayList<>(types));result.putAll(files.settings());result.put("uploadAvailable",available&&"JPA_BLOB".equals(environment.getProperty("gcare.credential.storage-mode")));}
  catch(CredentialFailure ignored){ }
  result.put("selectionAvailable",available&&"JPA_BLOB".equals(environment.getProperty("gcare.credential.storage-mode"))&&!((List<?>)result.get("documentTypes")).isEmpty());
  String version=environment.getProperty("gcare.credential.scanner.policy-version");result.put("inspectionAvailable",version!=null&&version.matches("[A-Za-z0-9_-]{1,64}")&&scanner.isConfigured());
  result.put("archiveAvailable","ARCHIVE".equals(environment.getProperty("gcare.credential.deletion-mode")));return result;
 }
 @Transactional public Map<String,Object> upload(Authentication auth,String type,String key,MultipartFile file) {
  String owner=owner(auth);consent(auth);uuid(key);policy(type);long max=files.maxBytes();
  if(file==null||file.getSize()==0)throw new CredentialFailure(400,"EMPTY_CREDENTIAL_FILE");
  if(file.getSize()>max)throw new CredentialFailure(413,"CREDENTIAL_FILE_TOO_LARGE");
  CaregiverProfileWorking working=profiles.find(owner,true);
  if(working==null||working.getPayload()==null)throw new CredentialFailure(409,"CREDENTIAL_PROFILE_REQUIRED");
  byte[] clear=null;
  try {
   clear=read(file,max);String name=file.getOriginalFilename();String mime=files.validate(name,file.getContentType(),clear);String hash=checksum(clear);
   CredentialDoc previous=repository.request(owner,key);
   if(previous!=null) {
    if(!previous.getDocumentType().equals(type)||!previous.getChecksum().equals(hash)
      ||!name.equals(cipher.decrypt(previous.getFilename(),previous.getCredentialId(),owner,"credentialFilename")))throw new CredentialFailure(409,"CREDENTIAL_CREATE_CONFLICT");
    return detailOwned(owner,previous.getCredentialId());
   }
   String id=UUID.randomUUID().toString();
   CredentialDoc document=new CredentialDoc(id,working,type,repository.nextVersion(owner,type),key,
    cipher.encrypt(name,id,owner,"credentialFilename"),cipher.encryptBytes(clear,id,owner,"credentialContent"),hash,mime,clear.length);
   repository.insert(document);selectDocument(working,type,document);repository.flush();
   return detailOwned(owner,id);
  } finally {if(clear!=null)Arrays.fill(clear,(byte)0);}
 }
 public Map<String,Object> list(Authentication auth,int page,int size) {
  return list(auth,page,size,"","","","ALL","createdAt,desc");
 }
 public Map<String,Object> list(Authentication auth,int page,int size,String q,String type,String status,String archive,String sort) {
  String owner=owner(auth);consent(auth);if(page<0||page>1000000||size<1||size>100)throw new CredentialFailure(400,"INVALID_CREDENTIAL_PAGE");
  CredentialSearch search;try{search=new CredentialSearch(q,type,status,archive,sort);}catch(IllegalArgumentException failure){throw new CredentialFailure(400,"INVALID_CREDENTIAL_SEARCH");}
  Set<String> selected=selectedIds(owner);
  List<Map<String,Object>> items=new ArrayList<>();for(Object[] row:repository.search(owner,search,page,size))items.add(view(owner,row,selected));
  Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(owner,search));result.put("page",page);result.put("size",size);return result;
 }
 public Map<String,Object> detail(Authentication auth,String id){String owner=owner(auth);consent(auth);uuid(id);return detailOwned(owner,id);}
 public boolean mayRecordInspection(Authentication auth) {
  if(!access.hasRole(auth,"CAREGIVER")||((MemberPrincipal)auth.getPrincipal()).getMemberId().length()>255)return false;
  String code=environment.getProperty("gcare.consent.credential-item-code");
  if(code==null||!code.matches("[A-Za-z0-9_-]{1,64}"))return false;
  try {
   boolean specific=false;
   for(Map<String,Object> item:consents.ownConsents(auth)) {
    if(Boolean.TRUE.equals(item.get("required"))&&!Boolean.TRUE.equals(item.get("satisfied")))return false;
    if(code.equals(item.get("itemCode")))specific=Boolean.TRUE.equals(item.get("satisfied"));
   }
   return specific;
  }catch(ConsentFailure ignored){return false;}
 }
 public void requireDownload(Authentication auth,String id){detail(auth,id);throw new CredentialFailure(423,"CREDENTIAL_QUARANTINED");}
 public Map<String,Object> selection(Authentication auth,String type){String owner=owner(auth);consent(auth);typeCode(type);return selectionView(owner,type);}
 @Transactional public Map<String,Object> select(Authentication auth,String type,CredentialSelectionInput input) {
  String owner=owner(auth);consent(auth);policy(type);
  if(input==null||input.expectedRevision==null||input.expectedRevision < -1)throw new CredentialFailure(400,"INVALID_CREDENTIAL_REVISION");
  CaregiverProfileWorking working=profiles.find(owner,true);
  if(working==null||working.getPayload()==null)throw new CredentialFailure(409,"CREDENTIAL_PROFILE_REQUIRED");
  CredentialSelection current=repository.selection(owner,type);long actual=current==null?-1:current.getRevision();
  if(input.credentialId!=null)uuid(input.credentialId);
  String existing=current==null?null:current.getCredentialId();
  if((input.expectedRevision==actual||current!=null&&input.expectedRevision==actual-1)&&Objects.equals(existing,input.credentialId))return selectionView(owner,type);
  if(input.expectedRevision!=actual)throw new CredentialFailure(409,"CREDENTIAL_SELECTION_CONFLICT");
  CredentialDoc doc=input.credentialId==null?null:repository.owned(owner,input.credentialId);
  if(input.credentialId!=null&&(doc==null||!type.equals(doc.getDocumentType())||doc.isArchived()))throw new CredentialFailure(400,"INVALID_CREDENTIAL_SELECTION");
  selectDocument(working,type,doc);repository.flush();return selectionView(owner,type);
 }
 @Transactional public void archive(Authentication auth,String id,long expected) {
  String owner=owner(auth);consent(auth);uuid(id);CaregiverProfileWorking working=profiles.find(owner,true);
  CredentialDoc doc=repository.owned(owner,id);if(doc==null)throw new CredentialFailure(404,"CREDENTIAL_NOT_FOUND");
  long actual=doc.getRevision();
  if(doc.isArchived()&&(expected==actual||expected==actual-1))return;
  if(expected!=actual)throw new CredentialFailure(412,"CREDENTIAL_REVISION_CONFLICT");
  if(!"ARCHIVE".equals(environment.getProperty("gcare.credential.deletion-mode")))throw new CredentialFailure(503,"CREDENTIAL_DELETION_POLICY_UNAVAILABLE");
  CredentialSelection selected=repository.selection(owner,doc.getDocumentType());
  if(selected!=null&&id.equals(selected.getCredentialId())){selected.select(null);working.evidenceChanged();}
  doc.archive();repository.flush();
 }
 private void selectDocument(CaregiverProfileWorking working,String type,CredentialDoc doc) {
  CredentialSelection selected=repository.selection(working.getMemberId(),type);
  if(selected==null){selected=new CredentialSelection(working,type);selected.select(doc);repository.insert(selected);}
  else selected.select(doc);
  working.evidenceChanged();
 }
 private Map<String,Object> selectionView(String owner,String type) {
  CredentialSelection selected=repository.selection(owner,type);CaregiverProfileWorking working=profiles.find(owner,false);
  Map<String,Object> result=new LinkedHashMap<>();result.put("documentType",type);result.put("credentialId",selected==null?null:selected.getCredentialId());
  result.put("revision",selected==null?-1L:selected.getRevision());result.put("workingRevision",working==null?-1L:working.getRevision());return result;
 }
 private Set<String> selectedIds(String owner){Set<String> ids=new HashSet<>();for(CredentialSelection selected:repository.selections(owner))if(selected.getCredentialId()!=null)ids.add(selected.getCredentialId());return ids;}
 private void typeCode(String type){if(type==null||!type.matches("[A-Za-z0-9_-]{1,64}"))throw new CredentialFailure(400,"INVALID_CREDENTIAL_TYPE");}
 private Map<String,Object> detailOwned(String owner,String id) {
  List<Object[]> rows=repository.metadata(owner,id,0,1);if(rows.isEmpty())throw new CredentialFailure(404,"CREDENTIAL_NOT_FOUND");return view(owner,rows.get(0),selectedIds(owner));
 }
 private Map<String,Object> view(String owner,Object[] row,Set<String> selected) {
  Map<String,Object> result=new LinkedHashMap<>();String id=(String)row[0];result.put("credentialId",id);result.put("documentType",row[1]);result.put("documentVersion",row[2]);
  result.put("filename",cipher.decrypt((byte[])row[3],id,owner,"credentialFilename"));result.put("mediaType",row[4]);result.put("byteSize",row[5]);
  result.put("scanStatus",row[6]);result.put("createdAt",row[7]);result.put("revision",row[8]);result.put("archived",row[9]!=null);result.put("selected",row[9]==null&&selected.contains(id));return result;
 }
 private byte[] read(MultipartFile file,long max) {
  try(InputStream input=file.getInputStream();ByteArrayOutputStream output=new ByteArrayOutputStream()) {
   byte[] buffer=new byte[8192];try {int count;while((count=input.read(buffer))!=-1){if((long)output.size()+count>max)throw new CredentialFailure(413,"CREDENTIAL_FILE_TOO_LARGE");output.write(buffer,0,count);}return output.toByteArray();}
   finally {Arrays.fill(buffer,(byte)0);}
  } catch(IOException failure){throw new CredentialFailure(503,"CREDENTIAL_READ_UNAVAILABLE");}
 }
 static String checksum(byte[] data) {
  try {byte[] hash=MessageDigest.getInstance("SHA-256").digest(data);StringBuilder result=new StringBuilder();for(byte value:hash)result.append(String.format(Locale.ROOT,"%02x",value&255));return result.toString();}
  catch(NoSuchAlgorithmException failure){throw new CredentialFailure(503,"CREDENTIAL_STORAGE_UNAVAILABLE");}
 }
 private String owner(Authentication auth) {
  if(!access.hasRole(auth,"CAREGIVER"))throw new CredentialFailure(403,"ACCESS_DENIED");String owner=((MemberPrincipal)auth.getPrincipal()).getMemberId();
  if(owner.length()>255)throw new CredentialFailure(400,"INVALID_MEMBER_ID");return owner;
 }
 private void consent(Authentication auth) {
  consents.requireRequiredConsents(auth);String code=environment.getProperty("gcare.consent.credential-item-code");
  if(code==null||!code.matches("[A-Za-z0-9_-]{1,64}"))throw new CredentialFailure(503,"CREDENTIAL_CONSENT_POLICY_UNAVAILABLE");
  try {if(!Boolean.TRUE.equals(consents.ownConsent(auth,code).get("satisfied")))throw new CredentialFailure(403,"CREDENTIAL_CONSENT_REQUIRED");}
  catch(ConsentFailure failure){if(failure.getStatus()==404)throw new CredentialFailure(503,"CREDENTIAL_CONSENT_POLICY_UNAVAILABLE");throw failure;}
 }
 private void policy(String type) {
  typeCode(type);
  if(!"JPA_BLOB".equals(environment.getProperty("gcare.credential.storage-mode")))throw new CredentialFailure(503,"CREDENTIAL_STORAGE_POLICY_UNAVAILABLE");
  if(!approvedTypes().contains(type))throw new CredentialFailure(400,"INVALID_CREDENTIAL_TYPE");
 }
 private Set<String> approvedTypes(){String configured=environment.getProperty("gcare.credential.document-types");
  if(configured==null||configured.isEmpty())throw new CredentialFailure(503,"CREDENTIAL_TYPE_POLICY_UNAVAILABLE");
  Set<String> types=new LinkedHashSet<>();for(String value:configured.split(",",-1)){String code=value.trim();if(!code.matches("[A-Za-z0-9_-]{1,64}")||!types.add(code))throw new CredentialFailure(503,"CREDENTIAL_TYPE_POLICY_UNAVAILABLE");}return types;
 }
 private void uuid(String id){if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new CredentialFailure(400,"INVALID_CREDENTIAL_IDENTIFIER");}
}

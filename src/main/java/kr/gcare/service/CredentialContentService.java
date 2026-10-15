package kr.gcare.service;

import java.util.Arrays;
import kr.gcare.persistence.credential.*;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Releases decrypted credential bytes only for CLEAN, unarchived files to the owner or to an administrator reviewing a linked submission. */
@Service @Transactional(readOnly=true)
public class CredentialContentService {
 private static final String UUID="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
 private final CredentialService credentials;private final CredentialRepository repository;private final SensitiveFieldCipher cipher;private final AccessPolicy access;
 public CredentialContentService(CredentialService credentials,CredentialRepository repository,SensitiveFieldCipher cipher,AccessPolicy access){this.credentials=credentials;this.repository=repository;this.cipher=cipher;this.access=access;}
 public Content own(Authentication auth,String id){
  credentials.detail(auth,id);String owner=((MemberPrincipal)auth.getPrincipal()).getMemberId();
  CredentialDoc document=repository.owned(owner,id);if(document==null)throw new CredentialFailure(404,"CREDENTIAL_NOT_FOUND");
  return open(owner,document);
 }
 public Content submitted(Authentication auth,String submissionId,String id){
  if(!access.hasRole(auth,"ADMIN"))throw new CredentialFailure(403,"ACCESS_DENIED");
  if(submissionId==null||!submissionId.matches(UUID)||id==null||!id.matches(UUID))throw new CredentialFailure(400,"INVALID_CREDENTIAL_IDENTIFIER");
  CredentialDoc document=repository.submitted(submissionId,id);if(document==null)throw new CredentialFailure(404,"CREDENTIAL_NOT_FOUND");
  return open(document.getMemberId(),document);
 }
 private Content open(String owner,CredentialDoc document){
  if(document.isArchived())throw new CredentialFailure(423,"CREDENTIAL_ARCHIVED");
  if(!"CLEAN".equals(document.getScanStatus()))throw new CredentialFailure(423,"REJECTED".equals(document.getScanStatus())?"CREDENTIAL_REJECTED":"CREDENTIAL_QUARANTINED");
  String id=document.getCredentialId();byte[] clear=null;
  try {
   clear=cipher.decryptBytes(document.getContent(),id,owner,"credentialContent");
   if(clear.length!=document.getByteSize()||!CredentialService.checksum(clear).equals(document.getChecksum()))throw new CredentialFailure(503,"CREDENTIAL_INTEGRITY_FAILURE");
   Content result=new Content(document.getMediaType(),cipher.decrypt(document.getFilename(),id,owner,"credentialFilename"),clear);clear=null;return result;
  } catch(SensitiveDataException failure){throw new CredentialFailure(503,"CREDENTIAL_INTEGRITY_FAILURE");}
  finally {if(clear!=null)Arrays.fill(clear,(byte)0);}
 }
 /** The caller writes the body and then calls {@link #clear()}. */
 public static final class Content {
  public final String mediaType,filename;private final byte[] body;
  private Content(String mediaType,String filename,byte[] body){this.mediaType=mediaType;this.filename=filename;this.body=body;}
  public byte[] body(){return body;}
  public void clear(){Arrays.fill(body,(byte)0);}
 }
}

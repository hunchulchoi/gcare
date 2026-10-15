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
 private final CredentialService credentials;private final CredentialRepository repository;private final SensitiveFieldCipher cipher;private final AccessPolicy access;private final CredentialImageDerivatives derivatives;
 public CredentialContentService(CredentialService credentials,CredentialRepository repository,SensitiveFieldCipher cipher,AccessPolicy access,CredentialImageDerivatives derivatives){this.credentials=credentials;this.repository=repository;this.cipher=cipher;this.access=access;this.derivatives=derivatives;}
 public Content own(Authentication auth,String id){return own(auth,id,null);}
 public Content submitted(Authentication auth,String submissionId,String id){return submitted(auth,submissionId,id,null);}
 /** variant: null/empty = original, otherwise "thumbnail" or "display" (CLEAN images only; same permission and lock checks as the original). */
 public Content own(Authentication auth,String id,String variant){
  String wanted=variant(variant);
  credentials.detail(auth,id);String owner=((MemberPrincipal)auth.getPrincipal()).getMemberId();
  CredentialDoc document=repository.owned(owner,id);if(document==null)throw new CredentialFailure(404,"CREDENTIAL_NOT_FOUND");
  return open(owner,document,wanted);
 }
 public Content submitted(Authentication auth,String submissionId,String id,String variant){
  String wanted=variant(variant);
  if(!access.hasRole(auth,"ADMIN"))throw new CredentialFailure(403,"ACCESS_DENIED");
  if(submissionId==null||!submissionId.matches(UUID)||id==null||!id.matches(UUID))throw new CredentialFailure(400,"INVALID_CREDENTIAL_IDENTIFIER");
  CredentialDoc document=repository.submitted(submissionId,id);if(document==null)throw new CredentialFailure(404,"CREDENTIAL_NOT_FOUND");
  return open(document.getMemberId(),document,wanted);
 }
 private static String variant(String value){
  if(value==null||value.isEmpty())return null;
  if("thumbnail".equals(value))return ImageDerivativeService.THUMBNAIL;
  if("display".equals(value))return ImageDerivativeService.DISPLAY;
  throw new CredentialFailure(400,"INVALID_CREDENTIAL_VARIANT");
 }
 private Content open(String owner,CredentialDoc document,String variant){
  if(document.isArchived())throw new CredentialFailure(423,"CREDENTIAL_ARCHIVED");
  if(!"CLEAN".equals(document.getScanStatus()))throw new CredentialFailure(423,"REJECTED".equals(document.getScanStatus())?"CREDENTIAL_REJECTED":"CREDENTIAL_QUARANTINED");
  String id=document.getCredentialId();byte[] clear=null;
  if(variant!=null)return derivative(owner,document,variant);
  try {
   clear=cipher.decryptBytes(document.getContent(),id,owner,"credentialContent");
   if(clear.length!=document.getByteSize()||!CredentialService.checksum(clear).equals(document.getChecksum()))throw new CredentialFailure(503,"CREDENTIAL_INTEGRITY_FAILURE");
   Content result=new Content(document.getMediaType(),cipher.decrypt(document.getFilename(),id,owner,"credentialFilename"),clear);clear=null;return result;
  } catch(SensitiveDataException failure){throw new CredentialFailure(503,"CREDENTIAL_INTEGRITY_FAILURE");}
  finally {if(clear!=null)Arrays.fill(clear,(byte)0);}
 }
 private Content derivative(String owner,CredentialDoc document,String variant){
  String id=document.getCredentialId();
  if(!CredentialImageDerivatives.isImage(document.getMediaType()))throw new CredentialFailure(404,"CREDENTIAL_DERIVATIVE_NOT_APPLICABLE");
  if(!derivatives.ensure(id))throw new CredentialFailure(404,"CREDENTIAL_DERIVATIVE_UNAVAILABLE");
  CredentialImageDerivatives.Stored stored=derivatives.read(id,owner,variant);
  if(stored==null)throw new CredentialFailure(404,"CREDENTIAL_DERIVATIVE_UNAVAILABLE");
  String extension="image/png".equals(stored.mediaType)?"png":"jpg";
  return new Content(stored.mediaType,variant.toLowerCase(java.util.Locale.ROOT)+"."+extension,stored.body);
 }
 /** The caller writes the body and then calls {@link #clear()}. */
 public static final class Content {
  public final String mediaType,filename;private final byte[] body;
  private Content(String mediaType,String filename,byte[] body){this.mediaType=mediaType;this.filename=filename;this.body=body;}
  public byte[] body(){return body;}
  public void clear(){Arrays.fill(body,(byte)0);}
 }
}

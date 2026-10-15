package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.credential.*;
import kr.gcare.persistence.image.*;
import kr.gcare.security.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates and reads the encrypted display/thumbnail copies of CLEAN credential images.
 * Generation runs in its own transaction after the CLEAN transition has committed (a failed derivative never blocks or
 * rolls back the antivirus result) and is retried lazily by the first variant request. It is idempotent: the
 * (owner kind, owner ref, variant) unique key rejects a concurrent duplicate and the loser re-checks the stored result.
 */
@Service
public class CredentialImageDerivatives {
 static final String KIND="CREDENTIAL";
 private final CredentialRepository files;private final ImageDerivativeRepository derivatives;private final ImageDerivativeService images;
 private final SensitiveFieldCipher cipher;private final TransactionTemplate writes,reads;
 public CredentialImageDerivatives(CredentialRepository files,ImageDerivativeRepository derivatives,ImageDerivativeService images,SensitiveFieldCipher cipher,PlatformTransactionManager transactions){
  this.files=files;this.derivatives=derivatives;this.images=images;this.cipher=cipher;
  writes=new TransactionTemplate(transactions);writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  reads=new TransactionTemplate(transactions);reads.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);reads.setReadOnly(true);
 }
 /** True when both variants exist afterwards. False when the file is not an eligible CLEAN image or cannot be decoded safely. */
 public boolean ensure(String credentialId){
  if(complete(credentialId))return true;
  try{return Boolean.TRUE.equals(writes.execute(status->create(credentialId)));}
  catch(ImageDerivativeService.Failure failure){return false;}
  catch(RuntimeException failure){
   // A concurrent request may have won the unique key; accept that result, otherwise surface the real failure.
   if(complete(credentialId))return true;throw failure;
  }
 }
 private boolean complete(String credentialId){return Boolean.TRUE.equals(reads.execute(status->derivatives.count(KIND,credentialId)==2));}

 private boolean create(String id){
  CredentialDoc document=files.byId(id);
  if(document==null||document.isArchived()||!"CLEAN".equals(document.getScanStatus())||!isImage(document.getMediaType()))return false;
  String owner=document.getMemberId();byte[] clear=null;
  try{
   clear=cipher.decryptBytes(document.getContent(),id,owner,"credentialContent");
   if(clear.length!=document.getByteSize()||!CredentialService.checksum(clear).equals(document.getChecksum()))throw new CredentialFailure(503,"CREDENTIAL_INTEGRITY_FAILURE");
   for(ImageDerivativeService.Derivative value:images.derive(clear,document.getMediaType())){
    if(derivatives.find(KIND,id,value.variant)!=null)continue;
    derivatives.insert(new ImageDerivative(KIND,id,value.variant,value.mediaType,value.width,value.height,value.bytes.length,CredentialService.checksum(value.bytes),
     cipher.encryptBytes(value.bytes,id,owner,field(value.variant))));
    Arrays.fill(value.bytes,(byte)0);
   }
   return true;
  }catch(SensitiveDataException failure){throw new CredentialFailure(503,"CREDENTIAL_INTEGRITY_FAILURE");}
  finally{if(clear!=null)Arrays.fill(clear,(byte)0);}
 }
 static boolean isImage(String mediaType){return "image/png".equals(mediaType)||"image/jpeg".equals(mediaType);}
 static String field(String variant){return "credentialDerivative"+variant.substring(0,1)+variant.substring(1).toLowerCase(Locale.ROOT);}

 /** Decrypted derivative for an already authorized request, or null when it does not exist. The caller clears the body. */
 public Stored read(String credentialId,String owner,String variant){
  ImageDerivative row=reads.execute(status->derivatives.find(KIND,credentialId,variant));
  if(row==null)return null;
  byte[] clear=null;
  try{
   clear=cipher.decryptBytes(row.getContent(),credentialId,owner,field(variant));
   if(clear.length!=row.getByteSize()||!CredentialService.checksum(clear).equals(row.getChecksum()))throw new CredentialFailure(503,"CREDENTIAL_INTEGRITY_FAILURE");
   Stored result=new Stored(row.getMediaType(),clear);clear=null;return result;
  }catch(SensitiveDataException failure){throw new CredentialFailure(503,"CREDENTIAL_INTEGRITY_FAILURE");}
  finally{if(clear!=null)Arrays.fill(clear,(byte)0);}
 }
 public static final class Stored{public final String mediaType;public final byte[] body;Stored(String mediaType,byte[] body){this.mediaType=mediaType;this.body=body;}}
}

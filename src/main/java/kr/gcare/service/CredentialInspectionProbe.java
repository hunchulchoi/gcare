package kr.gcare.service;

import java.util.Arrays;
import kr.gcare.security.*;
import kr.gcare.persistence.credential.*;
import org.springframework.stereotype.Service;
import org.springframework.security.core.Authentication;

@Service
public class CredentialInspectionProbe {
 private final CredentialInspectionReader reader;
 private final SensitiveFieldCipher cipher;
 private final CredentialFileValidation files;
 private final ClamavScanner scanner;
 public CredentialInspectionProbe(CredentialInspectionReader reader,SensitiveFieldCipher cipher,CredentialFileValidation files,ClamavScanner scanner){
  this.reader=reader;this.cipher=cipher;this.files=files;this.scanner=scanner;
 }
 public Result inspectOwn(Authentication authentication,String id) {
  CredentialInspectionReader.Snapshot document=reader.readOwn(authentication,id);
  String owner=document.owner;
  byte[] clear=null;
  try {
   clear=cipher.decryptBytes(document.content,id,owner,"credentialContent");
   if(clear.length!=document.size||!CredentialService.checksum(clear).equals(document.checksum))throw new CredentialFailure(503,"CREDENTIAL_INTEGRITY_FAILURE");
   String filename=cipher.decrypt(document.filename,id,owner,"credentialFilename");
   files.validate(filename,document.mediaType,clear);
   return new Result(id,document.revision,document.checksum,scanner.scan(clear));
  } catch(SensitiveDataException failure){throw new CredentialFailure(503,"CREDENTIAL_INTEGRITY_FAILURE");}
  finally {if(clear!=null)Arrays.fill(clear,(byte)0);}
 }
 public static final class Result {
  public final String credentialId;
  public final long sourceRevision;
  public final String contentChecksum;
  public final ClamavScanner.Outcome outcome;
  private Result(String id,long revision,String hash,ClamavScanner.Outcome outcome){credentialId=id;sourceRevision=revision;contentChecksum=hash;this.outcome=outcome;}
 }
}

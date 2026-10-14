package kr.gcare.service;

import kr.gcare.persistence.credential.*;
import kr.gcare.security.MemberPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.core.Authentication;

@Service
public class CredentialInspectionReader {
 private final CredentialService credentials;private final CredentialRepository repository;
 public CredentialInspectionReader(CredentialService credentials,CredentialRepository repository){this.credentials=credentials;this.repository=repository;}
 @Transactional(readOnly=true) public Snapshot readOwn(Authentication auth,String id){
  credentials.detail(auth,id);String owner=((MemberPrincipal)auth.getPrincipal()).getMemberId();
  CredentialDoc document=repository.owned(owner,id);if(document==null)throw new CredentialFailure(404,"CREDENTIAL_NOT_FOUND");
  if(document.isArchived())throw new CredentialFailure(423,"CREDENTIAL_ARCHIVED");return new Snapshot(owner,document);
 }
 public static final class Snapshot {
  final String owner,id,checksum,mediaType;
  final long revision,size;
  final byte[] content,filename;
  private Snapshot(String owner,CredentialDoc doc){this.owner=owner;id=doc.getCredentialId();checksum=doc.getChecksum();mediaType=doc.getMediaType();revision=doc.getRevision();size=doc.getByteSize();content=doc.getContent();filename=doc.getFilename();}
 }
}

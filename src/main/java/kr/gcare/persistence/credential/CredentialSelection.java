package kr.gcare.persistence.credential;

import javax.persistence.*;
import kr.gcare.persistence.profile.CaregiverProfileWorking;

@Entity @Table(name="gcare_credential_selection")
public class CredentialSelection {
 @EmbeddedId private CredentialSelectionKey key;
 @MapsId("memberId") @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="member_id",nullable=false) private CaregiverProfileWorking working;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="credential_id") private CredentialDoc credential;
 @Column(name="credential_id",insertable=false,updatable=false) private String credentialId;
 @Version private Long revision;
 protected CredentialSelection(){ }
 public CredentialSelection(CaregiverProfileWorking working,String type){this.working=working;key=new CredentialSelectionKey(working.getMemberId(),type);}
 public void select(CredentialDoc doc){credential=doc;credentialId=doc==null?null:doc.getCredentialId();}
 public String getCredentialId(){return credentialId;}
 public Long getRevision(){return revision;}
}

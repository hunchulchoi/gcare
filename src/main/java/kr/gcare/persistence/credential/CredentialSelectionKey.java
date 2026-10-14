package kr.gcare.persistence.credential;

import java.io.Serializable;
import java.util.Objects;
import javax.persistence.*;

@Embeddable
public class CredentialSelectionKey implements Serializable {
 @Column(name="member_id",length=255) private String memberId;
 @Column(name="document_type",length=64) private String documentType;
 protected CredentialSelectionKey(){ }
 public CredentialSelectionKey(String owner,String type){memberId=owner;documentType=type;}
 @Override public boolean equals(Object other){if(!(other instanceof CredentialSelectionKey))return false;CredentialSelectionKey key=(CredentialSelectionKey)other;return Objects.equals(memberId,key.memberId)&&Objects.equals(documentType,key.documentType);}
 @Override public int hashCode(){return Objects.hash(memberId,documentType);}
}

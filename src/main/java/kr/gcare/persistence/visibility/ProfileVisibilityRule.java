package kr.gcare.persistence.visibility;
import java.util.*;
import javax.persistence.*;

@Entity @Table(name="gcare_profile_visibility_rule")
public class ProfileVisibilityRule {
 @Id @Column(name="rule_key",length=32,updatable=false) private String key;
 @Column(name="visible_fields",nullable=false,length=512) private String visibleFields;
 @Column(name="policy_version",nullable=false,length=64) private String policyVersion;
 @Version @Column(nullable=false) private Long revision;
 @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
 protected ProfileVisibilityRule(){}
 public ProfileVisibilityRule(List<String> fields,String policy){key="current";replace(fields,policy);}
 public void replace(List<String> fields,String policy){visibleFields=fields.isEmpty()?"[]":String.join(",",fields);policyVersion=policy;updatedAt=new Date();}
 public String getKey(){return key;}
 public List<String> getVisibleFields(){return visibleFields.equals("[]")?Collections.emptyList():Collections.unmodifiableList(Arrays.asList(visibleFields.split(",")));}
 public String getPolicyVersion(){return policyVersion;}
 public long getRevision(){return revision;}
 public Date getUpdatedAt(){return new Date(updatedAt.getTime());}
}

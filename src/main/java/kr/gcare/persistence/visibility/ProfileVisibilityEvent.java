package kr.gcare.persistence.visibility;
import java.util.*;
import javax.persistence.*;

@Entity @Table(name="gcare_profile_visibility_event",uniqueConstraints=@UniqueConstraint(name="uk_profile_visibility_revision",columnNames={"rule_key","source_revision"}))
public class ProfileVisibilityEvent {
 @Id @Column(name="event_id",length=36,updatable=false) private String eventId;
 @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="rule_key",nullable=false,updatable=false) private ProfileVisibilityRule rule;
 @Column(name="source_revision",nullable=false,updatable=false) private long revision;
 @Column(name="visible_fields",nullable=false,length=512,updatable=false) private String visibleFields;
 @Column(name="policy_version",nullable=false,length=64,updatable=false) private String policyVersion;
 @Column(name="actor_member_id",nullable=false,length=255,updatable=false) private String actorMemberId;
 @Temporal(TemporalType.TIMESTAMP) @Column(name="occurred_at",nullable=false,updatable=false) private Date occurredAt;
 protected ProfileVisibilityEvent(){}
 public ProfileVisibilityEvent(ProfileVisibilityRule rule,String actor){eventId=UUID.randomUUID().toString();this.rule=rule;revision=rule.getRevision();visibleFields=rule.getVisibleFields().isEmpty()?"[]":String.join(",",rule.getVisibleFields());policyVersion=rule.getPolicyVersion();actorMemberId=actor;occurredAt=rule.getUpdatedAt();}
 public String getEventId(){return eventId;}
 public long getRevision(){return revision;}
 public List<String> getVisibleFields(){return visibleFields.equals("[]")?Collections.emptyList():Collections.unmodifiableList(Arrays.asList(visibleFields.split(",")));}
 public String getPolicyVersion(){return policyVersion;}
 public String getActorMemberId(){return actorMemberId;}
 public Date getOccurredAt(){return new Date(occurredAt.getTime());}
}

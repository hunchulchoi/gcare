package kr.gcare.persistence.voucher;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

@Entity
@Table(name="gcare_voucher_eligible_event")
public class VoucherEligibleUserEvent {
    @Id @Column(name="event_id",length=36,updatable=false) private String eventId;
    @Column(name="member_id",nullable=false,length=255,updatable=false) private String memberId;
    @Column(name="category_code",nullable=false,length=64,updatable=false) private String categoryCode;
    @Column(name="event_action",nullable=false,length=16,updatable=false) private String action;
    @Column(name="eligibility_status",nullable=false,length=16,updatable=false) private String eligibilityStatus;
    @Column(name="actor_member_id",nullable=false,length=255,updatable=false) private String actorMemberId;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="occurred_at",nullable=false,updatable=false) private Date occurredAt;
    protected VoucherEligibleUserEvent() { }
    public VoucherEligibleUserEvent(VoucherEligibleUser user,String action,String actor) {
        eventId=UUID.randomUUID().toString();memberId=user.getMemberId();categoryCode=user.getCategoryCode();
        this.action=action;eligibilityStatus=user.getEligibilityStatus();actorMemberId=actor;occurredAt=new Date();
    }
    public String getEventId(){return eventId;}
    public String getMemberId(){return memberId;}
    public String getCategoryCode(){return categoryCode;}
    public String getAction(){return action;}
    public String getEligibilityStatus(){return eligibilityStatus;}
    public String getActorMemberId(){return actorMemberId;}
    public Date getOccurredAt(){return new Date(occurredAt.getTime());}
}

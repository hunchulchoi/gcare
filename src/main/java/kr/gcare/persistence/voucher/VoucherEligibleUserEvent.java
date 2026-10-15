package kr.gcare.persistence.voucher;

import java.time.LocalDate;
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
    @Column(name="valid_from",updatable=false) private LocalDate validFrom;
    @Column(name="valid_to",updatable=false) private LocalDate validTo;
    @Column(name="before_category_code",length=64,updatable=false) private String beforeCategoryCode;
    @Column(name="before_status",length=16,updatable=false) private String beforeStatus;
    @Column(name="before_valid_from",updatable=false) private LocalDate beforeValidFrom;
    @Column(name="before_valid_to",updatable=false) private LocalDate beforeValidTo;
    @Column(name="source_revision",updatable=false) private Long revision;
    @Column(name="actor_member_id",nullable=false,length=255,updatable=false) private String actorMemberId;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="occurred_at",nullable=false,updatable=false) private Date occurredAt;
    protected VoucherEligibleUserEvent() { }
    /** @param before state before the change; null for the first registration/upload of a member. */
    public VoucherEligibleUserEvent(VoucherEligibleUser user,String action,String actor,VoucherEligibleUser.Snapshot before) {
        eventId=UUID.randomUUID().toString();memberId=user.getMemberId();categoryCode=user.getCategoryCode();
        this.action=action;eligibilityStatus=user.getEligibilityStatus();validFrom=user.getValidFrom();validTo=user.getValidTo();
        revision=user.getRevision();actorMemberId=actor;occurredAt=new Date();
        if(before!=null){beforeCategoryCode=before.categoryCode;beforeStatus=before.status;beforeValidFrom=before.validFrom;beforeValidTo=before.validTo;}
    }
    public String getEventId(){return eventId;}
    public String getMemberId(){return memberId;}
    public String getCategoryCode(){return categoryCode;}
    public String getAction(){return action;}
    public String getEligibilityStatus(){return eligibilityStatus;}
    public String getActorMemberId(){return actorMemberId;}
    public Date getOccurredAt(){return new Date(occurredAt.getTime());}
}

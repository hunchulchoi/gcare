package kr.gcare.persistence.match;

import java.util.*;
import javax.persistence.*;
import kr.gcare.persistence.demand.CareDemandSnapshot;
import kr.gcare.persistence.demand.CareDemand;
import kr.gcare.persistence.demand.DemandChildSnapshot;

@Entity @Table(name="gcare_match_request",indexes={
    @Index(name="ix_match_owner_created",columnList="member_id,created_at"),
    @Index(name="ix_match_schedule_status",columnList="care_start_at,care_end_at,status")})
public class MatchRequest {
    @Id @Column(name="match_request_id",length=36,updatable=false) private String matchRequestId;
    @Column(name="member_id",nullable=false,length=255,updatable=false) private String memberId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="demand_id",nullable=false,updatable=false) private CareDemand demand;
    @ManyToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="demand_snapshot_id",nullable=false,updatable=false) private CareDemandSnapshot snapshot;
    @ManyToMany(fetch=FetchType.LAZY)
    @JoinTable(name="gcare_match_request_child",joinColumns=@JoinColumn(name="match_request_id"),
        inverseJoinColumns=@JoinColumn(name="child_snapshot_id"))
    private Set<DemandChildSnapshot> children=new LinkedHashSet<>();
    @Column(name="caregiver_id",nullable=false,length=255,updatable=false) private String caregiverId;
    @Column(name="status",nullable=false,length=32) private String status;
    @Column(name="cancel_cause",length=32) private String cancelCause;
    @Column(name="care_start_at",nullable=false,updatable=false) private long careStartAt;
    @Column(name="care_end_at",nullable=false,updatable=false) private long careEndAt;
    @Column(name="user_confirmed",nullable=false) private boolean userConfirmed;
    @Column(name="caregiver_confirmed",nullable=false) private boolean caregiverConfirmed;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="user_confirmed_at") private Date userConfirmedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="caregiver_confirmed_at") private Date caregiverConfirmedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="confirmed_at") private Date confirmedAt;
    /** Last moment both sides may still confirm (ICARE-26); set when the caregiver approves, null before. */
    @Temporal(TemporalType.TIMESTAMP) @Column(name="confirm_deadline_at") private Date confirmDeadlineAt;
    /** Reason of a party's cancellation of a CONFIRMED match (ICARE-27), encrypted with SensitiveFieldCipher; null otherwise. */
    @Lob @Column(name="cancel_reason_enc") private byte[] cancelReason;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    protected MatchRequest() { }
    public MatchRequest(String owner,CareDemand demand,CareDemandSnapshot snapshot,String caregiver,long start,long end,Collection<DemandChildSnapshot> children) {
        this.matchRequestId=UUID.randomUUID().toString();this.memberId=owner;this.demand=demand;this.snapshot=snapshot;this.caregiverId=caregiver;
        this.careStartAt=start;this.careEndAt=end;this.children.addAll(children);this.status="REQUESTED";this.createdAt=new Date();this.updatedAt=new Date(createdAt.getTime());
    }
    public String getMatchRequestId(){return matchRequestId;}
    public String getStatus(){return status;}
    public Date getUpdatedAt(){return new Date(updatedAt.getTime());}
    public boolean cancelRequested() {
        return decideRequested("CANCELLED",null,new Date());
    }
    /** Administrator cancellation (ICARE-28, ICARE-27): a REQUESTED, APPROVED or CONFIRMED request. */
    public boolean adminCancelRequested(Date now) {
        if(!("REQUESTED".equals(status)||"APPROVED".equals(status)||"CONFIRMED".equals(status)))return false;
        status="CANCELLED";cancelCause="ADMIN_CORRECTION";updatedAt=new Date(now.getTime());return true;
    }
    /** Cancellation of a CONFIRMED match by one of its parties (ICARE-27); {@code cause} is USER_CONFIRMED_CANCEL or CAREGIVER_CONFIRMED_CANCEL. */
    public boolean confirmedCancelRequested(String cause,byte[] encryptedReason,Date now) {
        if(!"CONFIRMED".equals(status))return false;
        status="CANCELLED";cancelCause=cause;cancelReason=encryptedReason.clone();updatedAt=new Date(now.getTime());return true;
    }
    /** Automatic cancellation of an APPROVED request whose confirmation deadline passed (ICARE-26). */
    public boolean autoCancelRequested(Date now) {
        if(!"APPROVED".equals(status))return false;
        status="CANCELLED";cancelCause="AUTO_CANCEL";updatedAt=new Date(now.getTime());return true;
    }
    public Date getConfirmDeadlineAt(){return copy(confirmDeadlineAt);}
    public byte[] getCancelReason(){return cancelReason==null?null:cancelReason.clone();}
    public String getCancelCause(){return cancelCause;}
    /** Approval at {@code now}; the confirmation deadline is fixed here (ICARE-26). */
    public boolean approveRequested(Date now,Date deadline) {
        if(!decideRequested("APPROVED",null,now))return false;
        confirmDeadlineAt=new Date(deadline.getTime());return true;
    }
    public boolean declineRequested(){return decideRequested("CANCELLED","CAREGIVER_DECLINED",new Date());}
    private boolean decideRequested(String next,String cause,Date now) {
        if(!"REQUESTED".equals(status))return false;
        status=next;cancelCause=cause;updatedAt=new Date(now.getTime());return true;
    }
    public String getCaregiverId(){return caregiverId;}
    public String getMemberId(){return memberId;}
    public long getCareStartAt(){return careStartAt;}
    public long getCareEndAt(){return careEndAt;}
    public boolean isUserConfirmed(){return userConfirmed;}
    public boolean isCaregiverConfirmed(){return caregiverConfirmed;}
    public Date getUserConfirmedAt(){return copy(userConfirmedAt);}
    public Date getCaregiverConfirmedAt(){return copy(caregiverConfirmedAt);}
    public Date getConfirmedAt(){return copy(confirmedAt);}
    public boolean confirmEvidence(boolean caregiverSide) {
        if(!("REQUESTED".equals(status)||"APPROVED".equals(status)))return false;
        if(caregiverSide?caregiverConfirmed:userConfirmed)return false;
        Date now=new Date();
        if(caregiverSide){caregiverConfirmed=true;caregiverConfirmedAt=now;}else{userConfirmed=true;userConfirmedAt=now;}
        updatedAt=now;
        if(userConfirmed&&caregiverConfirmed){status="CONFIRMED";confirmedAt=now;}
        return true;
    }
    private Date copy(Date value){return value==null?null:new Date(value.getTime());}
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
}

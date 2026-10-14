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
        return decideRequested("CANCELLED",null);
    }
    public boolean approveRequested(){return decideRequested("APPROVED",null);}
    public boolean declineRequested(){return decideRequested("CANCELLED","CAREGIVER_DECLINED");}
    private boolean decideRequested(String next,String cause) {
        if(!"REQUESTED".equals(status))return false;
        status=next;cancelCause=cause;updatedAt=new Date();return true;
    }
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
}

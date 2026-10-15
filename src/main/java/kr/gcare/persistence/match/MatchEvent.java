package kr.gcare.persistence.match;

import java.util.*;
import javax.persistence.*;

@Entity @Table(name="gcare_match_event")
public class MatchEvent {
    @Id @Column(name="event_id",length=36,updatable=false) private String eventId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="match_request_id",nullable=false,updatable=false) private MatchRequest request;
    @Column(name="from_status",length=32,updatable=false) private String fromStatus;
    @Column(name="to_status",nullable=false,length=32,updatable=false) private String toStatus;
    @Column(name="actor_member_id",nullable=false,length=255,updatable=false) private String actorMemberId;
    @Column(name="actor_role",nullable=false,length=32,updatable=false) private String actorRole;
    @Lob @Column(name="evidence_snapshot",updatable=false) private String evidenceSnapshot;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="occurred_at",nullable=false,updatable=false) private Date occurredAt;
    protected MatchEvent() { }
    public String getEventId(){return eventId;}
    public MatchRequest getRequest(){return request;}
    public MatchEvent(MatchRequest request,String owner) {
        this(request,owner,null,"REQUESTED",request.getCreatedAt());
    }
    public MatchEvent(MatchRequest request,String owner,String from,String to,Date occurredAt) {
        this(request,owner,"USER",from,to,occurredAt);
    }
    public MatchEvent(MatchRequest request,String actor,String role,String from,String to,Date occurredAt) {
        this(request,actor,role,from,to,occurredAt,null);
    }
    public MatchEvent(MatchRequest request,String actor,String role,String from,String to,Date occurredAt,String evidence) {
        evidenceSnapshot=evidence;
        eventId=UUID.randomUUID().toString();this.request=request;fromStatus=from;toStatus=to;
        actorMemberId=actor;actorRole=role;this.occurredAt=new Date(occurredAt.getTime());
    }

}

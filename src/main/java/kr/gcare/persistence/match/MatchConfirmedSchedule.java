package kr.gcare.persistence.match;

import javax.persistence.*;

/** Confirmed schedule record; the unique key is a last guard for identical intervals, overlap is checked under caregiver window locks. */
@Entity @Table(name="gcare_match_confirmed_schedule",uniqueConstraints=@UniqueConstraint(
    name="uk_match_confirmed_schedule",columnNames={"caregiver_id","care_start_at","care_end_at"}))
public class MatchConfirmedSchedule {
    @Id @Column(name="match_request_id",length=36,updatable=false) private String matchRequestId;
    @MapsId @OneToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="match_request_id",nullable=false,updatable=false) private MatchRequest request;
    @Column(name="caregiver_id",nullable=false,length=255,updatable=false) private String caregiverId;
    @Column(name="care_start_at",nullable=false,updatable=false) private long careStartAt;
    @Column(name="care_end_at",nullable=false,updatable=false) private long careEndAt;
    protected MatchConfirmedSchedule() { }
    public MatchConfirmedSchedule(MatchRequest request) {
        this.request=request;matchRequestId=request.getMatchRequestId();caregiverId=request.getCaregiverId();
        careStartAt=request.getCareStartAt();careEndAt=request.getCareEndAt();
    }
}

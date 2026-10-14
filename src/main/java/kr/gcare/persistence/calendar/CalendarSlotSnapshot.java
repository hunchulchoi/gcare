package kr.gcare.persistence.calendar;

import java.util.*;
import javax.persistence.*;

@Entity @Table(name="gcare_calendar_history",uniqueConstraints=@UniqueConstraint(name="uk_calendar_history_revision",columnNames={"slot_id","source_revision"}))
public class CalendarSlotSnapshot {
    @Id @Column(name="snapshot_id",length=36,updatable=false) private String snapshotId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="slot_id",nullable=false,updatable=false) private CalendarSlot slot;
    @Column(name="source_revision",nullable=false,updatable=false) private long sourceRevision;
    @Column(nullable=false,length=16,updatable=false) private String kind;
    @Column(name="start_at",nullable=false,updatable=false) private long startAt;
    @Column(name="end_at",nullable=false,updatable=false) private long endAt;
    @Column(nullable=false,length=16,updatable=false) private String status;
    @Column(nullable=false,length=16,updatable=false) private String action;
    @Column(name="change_source",length=16,updatable=false) private String changeSource;
    @Lob @Column(name="reason_enc",updatable=false) private byte[] reason;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="occurred_at",nullable=false,updatable=false) private Date occurredAt;
    protected CalendarSlotSnapshot(){}
    public CalendarSlotSnapshot(CalendarSlot slot,String action){snapshotId=UUID.randomUUID().toString();this.slot=slot;sourceRevision=slot.getRevision();kind=slot.getKind();startAt=slot.getStartAt();endAt=slot.getEndAt();status=slot.getStatus();changeSource=slot.getSource();this.action=action;occurredAt=new Date();}
    public String getSource(){return changeSource==null?"CAREGIVER":changeSource;}
    public void protectReason(byte[] value){if(reason!=null)throw new IllegalStateException("SNAPSHOT_ALREADY_PROTECTED");reason=value==null?null:value.clone();}
    public String getSnapshotId(){return snapshotId;}public String getSlotId(){return slot.getSlotId();}public String getMemberId(){return slot.getMemberId();}
    public long getSourceRevision(){return sourceRevision;}public String getKind(){return kind;}public long getStartAt(){return startAt;}public long getEndAt(){return endAt;}
    public String getStatus(){return status;}public String getAction(){return action;}public Date getOccurredAt(){return new Date(occurredAt.getTime());}public byte[] getReason(){return reason==null?null:reason.clone();}
}

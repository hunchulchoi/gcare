package kr.gcare.persistence.calendar;

import java.util.Date;
import javax.persistence.*;

@Entity @Table(name="gcare_calendar_slot",indexes=@Index(name="ix_calendar_owner_start",columnList="member_id,start_at"))
public class CalendarSlot {
    @Id @Column(name="slot_id",length=36,updatable=false) private String slotId;
    @Column(name="member_id",nullable=false,length=255,updatable=false) private String memberId;
    @Column(nullable=false,length=16) private String kind;
    @Column(name="start_at",nullable=false) private long startAt;
    @Column(name="end_at",nullable=false) private long endAt;
    @Lob @Column(name="reason_enc") private byte[] reason;
    @Column(name="change_source",length=16) private String changeSource;
    @Version @Column(nullable=false) private Long revision;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="archived_at") private Date archivedAt;
    protected CalendarSlot(){}
    public CalendarSlot(String id,String owner){slotId=id;memberId=owner;changeSource="CAREGIVER";}
    public void replace(String kind,long start,long end,byte[] reason){this.kind=kind;startAt=start;endAt=end;this.reason=reason==null?null:reason.clone();updatedAt=new Date();}
    public void correctTimes(long start,long end){startAt=start;endAt=end;updatedAt=new Date(Math.max(System.currentTimeMillis(),updatedAt.getTime()+1));changeSource="ADMIN";}
    public void changedBy(String source){if(!source.equals("CAREGIVER")&&!source.equals("ADMIN"))throw new IllegalArgumentException("INVALID_CALENDAR_SOURCE");changeSource=source;}
    public String getSource(){return changeSource==null?"CAREGIVER":changeSource;}
    public void archive(){archivedAt=new Date();updatedAt=new Date(archivedAt.getTime());}
    public String getSlotId(){return slotId;}public String getMemberId(){return memberId;}public String getKind(){return kind;}
    public long getStartAt(){return startAt;}public long getEndAt(){return endAt;}public Long getRevision(){return revision;}
    public byte[] getReason(){return reason==null?null:reason.clone();}
    public String getStatus(){return archivedAt==null?"STORED":"ARCHIVED";}
    public Date getUpdatedAt(){return new Date(updatedAt.getTime());}
}

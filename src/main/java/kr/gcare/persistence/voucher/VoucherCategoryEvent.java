package kr.gcare.persistence.voucher;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

@Entity
@Table(name="gcare_voucher_category_event",uniqueConstraints=@UniqueConstraint(name="uk_voucher_category_event_rev",columnNames={"category_code","source_revision"}))
public class VoucherCategoryEvent {
    @Id @Column(name="event_id",length=36,updatable=false) private String eventId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY)
    @JoinColumn(name="category_code",nullable=false,updatable=false) private VoucherCategory category;
    @Column(name="source_revision",nullable=false,updatable=false) private long revision;
    @Column(name="event_action",nullable=false,length=16,updatable=false) private String action;
    @Column(nullable=false,length=128,updatable=false) private String name;
    @Column(name="category_status",nullable=false,length=16,updatable=false) private String status;
    @Column(name="actor_member_id",nullable=false,length=255,updatable=false) private String actorMemberId;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="occurred_at",nullable=false,updatable=false) private Date occurredAt;
    protected VoucherCategoryEvent() { }
    public VoucherCategoryEvent(VoucherCategory category,String action,String actor) {
        eventId=UUID.randomUUID().toString();this.category=category;revision=category.getRevision();this.action=action;
        name=category.getName();status=category.getStatus();actorMemberId=actor;occurredAt=new Date();
    }
    public String getEventId(){return eventId;}
    public long getRevision(){return revision;}
    public String getAction(){return action;}
    public String getName(){return name;}
    public String getStatus(){return status;}
    public String getActorMemberId(){return actorMemberId;}
    public Date getOccurredAt(){return new Date(occurredAt.getTime());}
}

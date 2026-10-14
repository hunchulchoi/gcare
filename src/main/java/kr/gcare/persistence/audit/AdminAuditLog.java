package kr.gcare.persistence.audit;

import java.util.*;
import javax.persistence.*;
import kr.gcare.persistence.calendar.*;

@Entity @Table(name="gcare_admin_audit",uniqueConstraints=@UniqueConstraint(name="uk_admin_audit_revision",columnNames={"entity_id","after_revision"}))
public class AdminAuditLog {
    @Id @Column(name="audit_id",length=36,updatable=false) private String auditId;
    @Column(name="admin_member_id",nullable=false,length=255,updatable=false) private String adminMemberId;
    @Column(name="entity_type",nullable=false,length=32,updatable=false) private String entityType;
    @Column(name="entity_id",nullable=false,length=36,updatable=false) private String entityId;
    @Column(nullable=false,length=16,updatable=false) private String action;
    @Column(name="before_revision",nullable=false,updatable=false) private long beforeRevision;
    @Column(name="before_start_at",nullable=false,updatable=false) private long beforeStartAt;
    @Column(name="before_end_at",nullable=false,updatable=false) private long beforeEndAt;
    @Column(name="before_status",nullable=false,length=16,updatable=false) private String beforeStatus;
    @Column(name="after_revision",nullable=false,updatable=false) private long afterRevision;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="after_snapshot_id",nullable=false,updatable=false) private CalendarSlotSnapshot afterSnapshot;
    @Lob @Column(name="reason_enc",nullable=false,updatable=false) private byte[] reason;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="occurred_at",nullable=false,updatable=false) private Date occurredAt;
    protected AdminAuditLog(){}
    public AdminAuditLog(String administrator,String action,long beforeRevision,long beforeStart,long beforeEnd,String beforeStatus,CalendarSlotSnapshot after){
        auditId=UUID.randomUUID().toString();adminMemberId=administrator;entityType="BLOCKED_SLOT";entityId=after.getSlotId();this.action=action;
        this.beforeRevision=beforeRevision;beforeStartAt=beforeStart;beforeEndAt=beforeEnd;this.beforeStatus=beforeStatus;afterRevision=after.getSourceRevision();afterSnapshot=after;occurredAt=new Date();
    }
    public void protectReason(byte[] value){if(reason!=null||value==null)throw new IllegalStateException("AUDIT_REASON_REQUIRED_ONCE");reason=value.clone();}
    public String getAuditId(){return auditId;}public String getAdminMemberId(){return adminMemberId;}public String getEntityId(){return entityId;}public String getAction(){return action;}
    public long getBeforeRevision(){return beforeRevision;}public long getBeforeStartAt(){return beforeStartAt;}public long getBeforeEndAt(){return beforeEndAt;}public String getBeforeStatus(){return beforeStatus;}
    public long getAfterRevision(){return afterRevision;}public CalendarSlotSnapshot getAfterSnapshot(){return afterSnapshot;}public Date getOccurredAt(){return new Date(occurredAt.getTime());}public byte[] getReason(){return reason==null?null:reason.clone();}
}

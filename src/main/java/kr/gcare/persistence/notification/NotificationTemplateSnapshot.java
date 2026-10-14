package kr.gcare.persistence.notification;

import java.util.Date;
import javax.persistence.*;

@Entity @Table(name="gcare_notify_template_history",uniqueConstraints=@UniqueConstraint(name="uk_notify_template_hist_rev",columnNames={"template_id","source_revision"}))
public class NotificationTemplateSnapshot {
    @Id @Column(name="snapshot_id",length=36,updatable=false) private String snapshotId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="template_id",nullable=false,updatable=false) private NotificationTemplateDraft template;
    @Column(name="source_revision",nullable=false,updatable=false) private long sourceRevision;
    @Column(nullable=false,length=128,updatable=false) private String name;
    @Column(nullable=false,length=16,updatable=false) private String channel;
    @Column(name="event_kind",nullable=false,length=64,updatable=false) private String eventKind;
    @Column(nullable=false,length=16,updatable=false) private String status;
    @Column(nullable=false,length=16,updatable=false) private String action;
    @Column(name="actor_member_id",nullable=false,length=255,updatable=false) private String actorMemberId;
    @Lob @Column(name="body_enc",nullable=false,updatable=false) private byte[] body;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="changed_at",nullable=false,updatable=false) private Date changedAt;
    protected NotificationTemplateSnapshot() { }
    public NotificationTemplateSnapshot(String id,NotificationTemplateDraft template,String action,String actor,byte[] body) {
        snapshotId=id;this.template=template;sourceRevision=template.getRevision();name=template.getName();channel=template.getChannel();eventKind=template.getEventKind();status=template.getStatus();
        this.action=action;actorMemberId=actor;this.body=body.clone();changedAt=new Date();
    }
    public String getSnapshotId(){return snapshotId;}
    public String getTemplateCode(){return template.getTemplateCode();}
    public int getTemplateVersion(){return template.getTemplateVersion();}
    public long getSourceRevision(){return sourceRevision;}
    public String getName(){return name;}
    public String getChannel(){return channel;}
    public String getEventKind(){return eventKind;}
    public String getStatus(){return status;}
    public String getAction(){return action;}
    public String getActorMemberId(){return actorMemberId;}
    public byte[] getBody(){return body.clone();}
    public Date getChangedAt(){return new Date(changedAt.getTime());}
}

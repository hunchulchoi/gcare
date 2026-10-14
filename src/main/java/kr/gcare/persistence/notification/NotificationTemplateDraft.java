package kr.gcare.persistence.notification;

import java.util.*;
import javax.persistence.*;

@Entity @Table(name="gcare_notify_template",uniqueConstraints=@UniqueConstraint(name="uk_notify_template_version",columnNames={"template_code","template_version"}))
public class NotificationTemplateDraft {
    @Id @Column(name="template_id",length=36,updatable=false) private String templateId;
    @Column(name="template_code",nullable=false,length=64,updatable=false) private String templateCode;
    @Column(name="template_version",nullable=false,updatable=false) private int templateVersion;
    @Column(nullable=false,length=128) private String name;
    @Column(nullable=false,length=16) private String channel;
    @Column(name="event_kind",nullable=false,length=64) private String eventKind;
    @Column(name="creator_member_id",nullable=false,length=255,updatable=false) private String creatorMemberId;
    @Lob @Column(name="body_enc",nullable=false) private byte[] body;
    @Version @Column(nullable=false) private Long revision;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="archived_at") private Date archivedAt;
    protected NotificationTemplateDraft() { }
    public NotificationTemplateDraft(String code,int version,String creator){templateId=UUID.randomUUID().toString();templateCode=code;templateVersion=version;creatorMemberId=creator;}
    public void replace(String name,String channel,String kind,byte[] body){this.name=name;this.channel=channel;eventKind=kind;this.body=body.clone();updatedAt=new Date();}
    public void archive(){archivedAt=new Date();updatedAt=new Date(archivedAt.getTime());}
    public String getTemplateId(){return templateId;}
    public String getTemplateCode(){return templateCode;}
    public int getTemplateVersion(){return templateVersion;}
    public String getName(){return name;}
    public String getChannel(){return channel;}
    public String getEventKind(){return eventKind;}
    public String getCreatorMemberId(){return creatorMemberId;}
    public byte[] getBody(){return body.clone();}
    public Long getRevision(){return revision;}
    public Date getUpdatedAt(){return new Date(updatedAt.getTime());}
    public String getStatus(){return archivedAt==null?"DRAFT":"ARCHIVED";}
}

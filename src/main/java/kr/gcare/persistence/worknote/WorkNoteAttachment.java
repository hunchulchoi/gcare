package kr.gcare.persistence.worknote;

import java.util.Date;
import javax.persistence.*;

/**
 * File attached to a work note. The note stays append-only; the attachment is a separate row. Content and original file name
 * are encrypted at rest. Only the inspection fields and the scan status change, and only QUARANTINED can move to CLEAN or REJECTED.
 */
@Entity @Table(name="gcare_work_note_attachment",
    uniqueConstraints=@UniqueConstraint(name="uk_work_note_attachment_request",columnNames={"note_id","request_key"}),
    indexes=@Index(name="ix_work_note_attachment_note",columnList="note_id,created_at"))
public class WorkNoteAttachment {
    public static final String QUARANTINED="QUARANTINED",CLEAN="CLEAN",REJECTED="REJECTED";
    @Id @Column(name="attachment_id",length=36,updatable=false) private String attachmentId;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="note_id",nullable=false,updatable=false) private WorkNote note;
    @Column(name="uploader_member_id",nullable=false,length=255,updatable=false) private String uploader;
    @Column(name="request_key",nullable=false,length=36,updatable=false) private String requestKey;
    @Lob @Column(name="filename_enc",nullable=false,updatable=false) private byte[] filename;
    @Lob @Column(name="content_enc",nullable=false,updatable=false) private byte[] content;
    @Column(name="content_checksum",nullable=false,length=64,updatable=false) private String checksum;
    @Column(name="media_type",nullable=false,length=64,updatable=false) private String mediaType;
    @Column(name="byte_size",nullable=false,updatable=false) private long byteSize;
    @Column(name="scan_status",nullable=false,length=16) private String scanStatus;
    @Column(name="inspection_outcome",length=32) private String inspectionOutcome;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="inspected_at") private Date inspectedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    @Version @Column(nullable=false) private Long revision;
    protected WorkNoteAttachment() { }
    public WorkNoteAttachment(String id,WorkNote note,String uploader,String requestKey,byte[] filename,byte[] content,String checksum,String mediaType,long size) {
        attachmentId=id;this.note=note;this.uploader=uploader;this.requestKey=requestKey;this.filename=filename.clone();this.content=content.clone();
        this.checksum=checksum;this.mediaType=mediaType;byteSize=size;scanStatus=QUARANTINED;createdAt=new Date();
    }
    public String getAttachmentId(){return attachmentId;}
    public String getNoteId(){return note.getNoteId();}
    public String getUploader(){return uploader;}
    public String getRequestKey(){return requestKey;}
    public byte[] getFilename(){return filename.clone();}
    public byte[] getContent(){return content.clone();}
    public String getChecksum(){return checksum;}
    public String getMediaType(){return mediaType;}
    public long getByteSize(){return byteSize;}
    public String getScanStatus(){return scanStatus;}
    public String getInspectionOutcome(){return inspectionOutcome;}
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
    public Long getRevision(){return revision;}
    /** Records a failed or deferred inspection; the file stays quarantined. */
    public void inspected(String outcome){inspectionOutcome=outcome;inspectedAt=new Date();}
    public boolean release(){if(!QUARANTINED.equals(scanStatus))return false;scanStatus=CLEAN;inspected("AV_PASSED");return true;}
    public boolean reject(){if(!QUARANTINED.equals(scanStatus))return false;scanStatus=REJECTED;inspected("MALWARE_FOUND");return true;}
}

package kr.gcare.persistence.worknote;

import java.util.Date;
import javax.persistence.*;

/** Append-only memo recorded at a business step. Every column is immutable; corrections are new notes. */
@Entity @Table(name="gcare_work_note",
    uniqueConstraints=@UniqueConstraint(name="uk_work_note_request",columnNames={"author_member_id","request_key"}),
    indexes={@Index(name="ix_work_note_case",columnList="case_key,created_at"),@Index(name="ix_work_note_subject",columnList="subject_type,subject_id,created_at")})
public class WorkNote {
    @Id @Column(name="note_id",length=36,updatable=false) private String noteId;
    @Enumerated(EnumType.STRING) @Column(name="subject_type",nullable=false,length=32,updatable=false) private WorkNoteSubjectType subjectType;
    @Column(name="subject_id",nullable=false,length=64,updatable=false) private String subjectId;
    @Column(name="case_key",nullable=false,length=128,updatable=false) private String caseKey;
    @Column(nullable=false,length=32,updatable=false) private String stage;
    @Column(name="linked_event_id",length=64,updatable=false) private String linkedEventId;
    @Column(name="author_member_id",nullable=false,length=255,updatable=false) private String authorMemberId;
    @Column(name="author_role",nullable=false,length=16,updatable=false) private String authorRole;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16,updatable=false) private WorkNoteVisibility visibility;
    @Lob @Column(name="body_enc",nullable=false,updatable=false) private byte[] body;
    @Column(name="request_key",nullable=false,length=36,updatable=false) private String requestKey;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    protected WorkNote() { }
    public WorkNote(String id,WorkNoteSubjectType type,String subjectId,String caseKey,String stage,String linkedEventId,
            String author,String role,WorkNoteVisibility visibility,byte[] body,String requestKey) {
        noteId=id;subjectType=type;this.subjectId=subjectId;this.caseKey=caseKey;this.stage=stage;this.linkedEventId=linkedEventId;
        authorMemberId=author;authorRole=role;this.visibility=visibility;this.body=body.clone();this.requestKey=requestKey;createdAt=new Date();
    }
    public String getNoteId(){return noteId;}
    public WorkNoteSubjectType getSubjectType(){return subjectType;}
    public String getSubjectId(){return subjectId;}
    public String getCaseKey(){return caseKey;}
    public String getStage(){return stage;}
    public String getLinkedEventId(){return linkedEventId;}
    public String getAuthorMemberId(){return authorMemberId;}
    public String getAuthorRole(){return authorRole;}
    public WorkNoteVisibility getVisibility(){return visibility;}
    public byte[] getBody(){return body.clone();}
    public String getRequestKey(){return requestKey;}
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
}

package kr.gcare.service;

import java.util.*;
import java.nio.charset.StandardCharsets;
import kr.gcare.persistence.worknote.*;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Append-only work notes. PUBLIC notes are readable by the case parties and administrators, INTERNAL by administrators and the author. */
@Service @Transactional(readOnly=true)
public class WorkNoteService {
    public static final int MAX_BODY=2000;
    private static final String UUID_PATTERN="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final String FIELD="workNoteBody";
    private final WorkNoteRepository repository;
    private final Map<WorkNoteSubjectType,WorkNoteSubjectResolver> resolvers=new EnumMap<>(WorkNoteSubjectType.class);
    private final ConsentService consents;
    private final AccessPolicy access;
    private final SensitiveFieldCipher cipher;
    private final WorkNoteAttachmentRepository attachments;
    public WorkNoteService(WorkNoteRepository repository,WorkNoteAttachmentRepository attachments,List<WorkNoteSubjectResolver> resolvers,ConsentService consents,AccessPolicy access,SensitiveFieldCipher cipher) {
        this.repository=repository;this.attachments=attachments;this.consents=consents;this.access=access;this.cipher=cipher;
        for(WorkNoteSubjectResolver r:resolvers)if(this.resolvers.put(r.type(),r)!=null)throw new IllegalStateException("Duplicate work note resolver");
    }
    public static final class Saved {
        public final Map<String,Object> value;public final boolean created;
        private Saved(Map<String,Object> value,boolean created){this.value=value;this.created=created;}
    }
    private static final class Actor {
        final String id;final boolean admin;
        Actor(String id,boolean admin){this.id=id;this.admin=admin;}
    }

    public Map<String,Object> timeline(Authentication auth,String type,String subjectId,int page,int size) {
        if(page<0||page>1000000||size<1||size>100)throw failure(400,"INVALID_WORK_NOTE_PAGE");
        Actor actor=actor(auth);WorkNoteSubjectType kind=type(type);WorkNoteSubjectResolver.Subject subject=subject(auth,actor,kind,subjectId);
        String caseKey=subject.caseRoot?subject.caseKey:null;
        List<Map<String,Object>> items=new ArrayList<>();
        List<WorkNote> notes=repository.timeline(caseKey,kind,subjectId,actor.id,actor.admin,page,size);
        List<String> ids=new ArrayList<>();for(WorkNote note:notes)ids.add(note.getNoteId());
        Map<String,List<WorkNoteAttachment>> files=attachments.byNotes(ids);
        for(WorkNote note:notes)items.add(view(note,actor,files.get(note.getNoteId())));
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);
        result.put("total",repository.count(caseKey,kind,subjectId,actor.id,actor.admin));result.put("page",page);result.put("size",size);return result;
    }

    public Map<String,Object> detail(Authentication auth,String noteId) {
        Actor actor=actor(auth);if(noteId==null||!noteId.matches(UUID_PATTERN))throw failure(400,"INVALID_WORK_NOTE_IDENTIFIER");
        WorkNote note=repository.find(noteId);if(note==null||!resolvers.containsKey(note.getSubjectType()))throw failure(404,"WORK_NOTE_NOT_FOUND");
        try{subject(auth,actor,note.getSubjectType(),note.getSubjectId());}catch(WorkNoteFailure f){throw failure(404,"WORK_NOTE_NOT_FOUND");}
        if(!actor.admin&&note.getVisibility()!=WorkNoteVisibility.PUBLIC&&!actor.id.equals(note.getAuthorMemberId()))throw failure(404,"WORK_NOTE_NOT_FOUND");
        return view(note,actor,attachments.byNotes(Collections.singleton(noteId)).get(noteId));
    }

    @Transactional public Saved append(Authentication auth,String key,WorkNoteInput input) {
        Actor actor=actor(auth);
        if(key==null||!key.matches(UUID_PATTERN))throw failure(400,"INVALID_WORK_NOTE_REQUEST_KEY");
        if(input==null||input.stage!=null&&!"NOTE".equals(input.stage))throw failure(400,"INVALID_WORK_NOTE_INPUT");
        WorkNoteVisibility visibility=visibility(input.visibility);
        if(!validBody(input.body))throw failure(400,"INVALID_WORK_NOTE_BODY");
        WorkNoteSubjectType kind=type(input.subjectType);WorkNoteSubjectResolver.Subject subject=subject(auth,actor,kind,input.subjectId);
        if(!actor.admin&&!subject.partyWritable)throw failure(409,"WORK_NOTE_STAGE_CLOSED");
        WorkNote replay=repository.byRequest(actor.id,key);
        if(replay!=null) {
            if(replay.getSubjectType()!=kind||!replay.getSubjectId().equals(input.subjectId)||!"NOTE".equals(replay.getStage())
                    ||replay.getVisibility()!=visibility||!body(replay).equals(input.body))throw failure(409,"WORK_NOTE_KEY_CONFLICT");
            return new Saved(view(replay,actor,null),false);
        }
        String id=UUID.randomUUID().toString();
        WorkNote note=new WorkNote(id,kind,input.subjectId,subject.caseKey,"NOTE",null,actor.id,actor.admin?"ADMIN":subject.roleOf(actor.id),
            visibility,cipher.encrypt(input.body,id,input.subjectId,FIELD),key);
        repository.insert(note);return new Saved(view(note,actor,null),true);
    }

    /** True when an optional transition memo is absent or valid. Transition services report their own typed error. */
    public boolean validDraft(WorkNoteDraft draft) {
        if(draft==null)return true;
        try{visibility(draft.visibility);}catch(WorkNoteFailure ignored){return false;}
        return validBody(draft.body);
    }
    /** Replay check for a transition: the stored linked memo must equal the retried one (both absent is equal). */
    public boolean matchesLinked(WorkNoteSubjectType type,String subjectId,String eventId,WorkNoteDraft draft) {
        WorkNote existing=repository.linked(type,subjectId,eventId);
        if(draft==null||existing==null)return draft==null&&existing==null;
        return existing.getVisibility().name().equals(draft.visibility)&&body(existing).equals(draft.body);
    }
    /**
     * Records a memo linked to a transition inside the caller's transaction. The caller has already authorized the
     * actor for the transition and validated the draft; a persistence failure rolls the transition back.
     */
    @Transactional public void appendLinked(String author,String role,WorkNoteSubjectType type,String subjectId,String caseKey,
            String stage,String eventId,WorkNoteDraft draft) {
        if(draft==null)return;
        if(!validDraft(draft))throw failure(400,"INVALID_WORK_NOTE_BODY");
        String id=UUID.randomUUID().toString();
        repository.insert(new WorkNote(id,type,subjectId,caseKey,stage,eventId,author,role,WorkNoteVisibility.valueOf(draft.visibility),
            cipher.encrypt(draft.body,id,subjectId,FIELD),id));
    }

    private Actor actor(Authentication auth) {
        if(!access.isMember(auth))throw failure(403,"ACCESS_DENIED");
        String id=((MemberPrincipal)auth.getPrincipal()).getMemberId();if(id.length()>255)throw failure(400,"INVALID_MEMBER_ID");
        boolean admin=access.hasRole(auth,"ADMIN");
        if(!admin)consents.requireRequiredConsents(auth);
        return new Actor(id,admin);
    }
    private WorkNoteSubjectType type(String value) {
        try{WorkNoteSubjectType kind=WorkNoteSubjectType.valueOf(value==null?"":value);if(resolvers.containsKey(kind))return kind;}
        catch(IllegalArgumentException ignored){ }
        throw failure(400,"INVALID_WORK_NOTE_SUBJECT");
    }
    private WorkNoteSubjectResolver.Subject subject(Authentication auth,Actor actor,WorkNoteSubjectType kind,String id) {
        if(id==null||!id.matches(UUID_PATTERN))throw failure(400,"INVALID_WORK_NOTE_SUBJECT");
        WorkNoteSubjectResolver.Subject subject=resolvers.get(kind).find(id);
        // Non-parties receive the same 404 as a missing subject so that existence is not disclosed.
        if(subject==null||!actor.admin&&(!subject.parties.contains(actor.id)||!access.hasRole(auth,subject.roleOf(actor.id))))throw failure(404,"WORK_NOTE_SUBJECT_NOT_FOUND");
        return subject;
    }
    private WorkNoteVisibility visibility(String value) {
        try{return WorkNoteVisibility.valueOf(value==null?"":value);}catch(IllegalArgumentException ignored){throw failure(400,"INVALID_WORK_NOTE_VISIBILITY");}
    }
    static boolean validBody(String body) {
        if(body==null||body.trim().isEmpty()||body.length()>MAX_BODY||!StandardCharsets.UTF_8.newEncoder().canEncode(body))return false;
        for(int n=0;n<body.length();n++){char c=body.charAt(n);if(Character.isISOControl(c)&&c!='\n'&&c!='\t')return false;}
        return true;
    }
    private String body(WorkNote note){return cipher.decrypt(note.getBody(),note.getNoteId(),note.getSubjectId(),FIELD);}
    private Map<String,Object> view(WorkNote note,Actor actor,List<WorkNoteAttachment> files) {
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("noteId",note.getNoteId());result.put("subjectType",note.getSubjectType().name());result.put("subjectId",note.getSubjectId());
        result.put("stage",note.getStage());result.put("linkedEventId",note.getLinkedEventId());result.put("authorRole",note.getAuthorRole());
        if(actor.admin)result.put("authorMemberId",note.getAuthorMemberId());
        result.put("mine",actor.id.equals(note.getAuthorMemberId()));result.put("visibility",note.getVisibility().name());
        result.put("body",body(note));result.put("createdAt",note.getCreatedAt());
        List<Map<String,Object>> attached=new ArrayList<>();if(files!=null)for(WorkNoteAttachment file:files)attached.add(attachmentView(file));
        result.put("attachments",attached);return result;
    }
    /** Managed note for linking an attachment inside the caller's transaction; the caller has already authorized the reader. */
    WorkNote noteReference(String noteId){return repository.find(noteId);}
    /** Metadata only; the file name is decrypted for a reader who already passed the note's visibility check. */
    public Map<String,Object> attachmentView(WorkNoteAttachment file) {
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("attachmentId",file.getAttachmentId());result.put("noteId",file.getNoteId());
        result.put("filename",cipher.decrypt(file.getFilename(),file.getAttachmentId(),file.getUploader(),WorkNoteAttachmentService.FILENAME_FIELD));
        result.put("mediaType",file.getMediaType());result.put("byteSize",file.getByteSize());result.put("status",file.getScanStatus());
        result.put("inspectionOutcome",file.getInspectionOutcome());result.put("image",WorkNoteAttachmentService.isImage(file.getMediaType()));
        result.put("createdAt",file.getCreatedAt());return result;
    }
    private WorkNoteFailure failure(int status,String code){return new WorkNoteFailure(status,code);}
}

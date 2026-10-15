package kr.gcare.service;

import java.security.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import kr.gcare.persistence.image.*;
import kr.gcare.persistence.worknote.*;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import kr.gcare.support.BoundedMultipart;

/**
 * Work-note attachments (ICARE-58 checkpoint 3). Upload rules are the credential upload rules (type, size, signature, image decode
 * limits). The file is stored encrypted and quarantined, scanned right after the upload and released to CLEAN only by an antivirus
 * pass. Reading follows the note: whoever may see the note may see its attachment, and only a CLEAN file is released.
 * Scanning and image work run outside the database transaction so that no connection is held during the scanner call.
 */
@Service
public class WorkNoteAttachmentService {
    public static final int MAX_PER_NOTE=3;
    public static final String FILENAME_FIELD="workNoteAttachmentFilename",CONTENT_FIELD="workNoteAttachmentContent",KIND="WORK_NOTE_ATTACHMENT";
    private static final String UUID_PATTERN="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private final WorkNoteService notes;private final WorkNoteAttachmentRepository repository;private final CredentialFileValidation files;
    private final SensitiveFieldCipher cipher;private final ClamavScanner scanner;private final ImageDerivativeRepository derivatives;private final ImageDerivativeService images;
    private final TransactionTemplate reads,writes;private final Semaphore capacity=new Semaphore(1);

    public WorkNoteAttachmentService(WorkNoteService notes,WorkNoteAttachmentRepository repository,CredentialFileValidation files,SensitiveFieldCipher cipher,
            ClamavScanner scanner,ImageDerivativeRepository derivatives,ImageDerivativeService images,PlatformTransactionManager transactions) {
        this.notes=notes;this.repository=repository;this.files=files;this.cipher=cipher;this.scanner=scanner;this.derivatives=derivatives;this.images=images;
        reads=new TransactionTemplate(transactions);reads.setReadOnly(true);
        writes=new TransactionTemplate(transactions);writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    public static boolean isImage(String mediaType){return "image/png".equals(mediaType)||"image/jpeg".equals(mediaType);}

    public static final class Saved {
        public final Map<String,Object> value;public final boolean created;
        private Saved(Map<String,Object> value,boolean created){this.value=value;this.created=created;}
    }

    /** Only the note's author, and only after the note passes the same visibility check as reading it. */
    public Saved upload(Authentication auth,String noteId,String key,MultipartFile file) {
        Map<String,Object> note=notes.detail(auth,noteId);
        if(key==null||!key.matches(UUID_PATTERN))throw failure(400,"INVALID_WORK_NOTE_REQUEST_KEY");
        if(!Boolean.TRUE.equals(note.get("mine")))throw failure(403,"WORK_NOTE_ATTACHMENT_AUTHOR_ONLY");
        String author=((MemberPrincipal)auth.getPrincipal()).getMemberId();
        byte[] clear=null;
        try {
            long max=policy(files::maxBytes);
            if(file==null||file.getSize()==0)throw failure(400,"INVALID_WORK_NOTE_ATTACHMENT");
            if(file.getSize()>max)throw failure(413,"WORK_NOTE_ATTACHMENT_TOO_LARGE");
            clear=BoundedMultipart.read(file,max);
            String name=file.getOriginalFilename();final byte[] data=clear;
            String mime=policy(()->files.validate(name,file.getContentType(),data));String hash=CredentialService.checksum(clear);
            final byte[] content=clear;
            Saved saved=writes.execute(status->store(author,noteId,key,name,mime,hash,content));
            if(saved.created)inspectBestEffort(saved.value.get("attachmentId").toString());
            return saved.created?new Saved(view(saved.value.get("attachmentId").toString()),true):saved;
        } catch(BoundedMultipart.TooLarge failure){throw failure(413,"WORK_NOTE_ATTACHMENT_TOO_LARGE");}
        catch(BoundedMultipart.Unavailable failure){throw failure(503,"WORK_NOTE_ATTACHMENT_READ_UNAVAILABLE");}
        finally {if(clear!=null)Arrays.fill(clear,(byte)0);}
    }
    private Saved store(String author,String noteId,String key,String name,String mime,String hash,byte[] clear) {
        WorkNoteAttachment previous=repository.byRequest(noteId,key);
        if(previous!=null) {
            if(!previous.getChecksum().equals(hash)||!name.equals(cipher.decrypt(previous.getFilename(),previous.getAttachmentId(),previous.getUploader(),FILENAME_FIELD)))
                throw failure(409,"WORK_NOTE_ATTACHMENT_KEY_CONFLICT");
            return new Saved(notes.attachmentView(previous),false);
        }
        if(repository.countByNote(noteId)>=MAX_PER_NOTE)throw failure(409,"WORK_NOTE_ATTACHMENT_LIMIT");
        String id=UUID.randomUUID().toString();
        WorkNote note=notes.noteReference(noteId);
        WorkNoteAttachment value=new WorkNoteAttachment(id,note,author,key,cipher.encrypt(name,id,author,FILENAME_FIELD),cipher.encryptBytes(clear,id,author,CONTENT_FIELD),hash,mime,clear.length);
        repository.insert(value);return new Saved(notes.attachmentView(value),true);
    }
    private Map<String,Object> view(String id){return reads.execute(status->notes.attachmentView(repository.find(id)));}

    /** Author-triggered retry for a file that is still quarantined (for example while the scanner was unavailable). */
    public Map<String,Object> inspect(Authentication auth,String noteId,String id) {
        Map<String,Object> note=notes.detail(auth,noteId);
        if(!Boolean.TRUE.equals(note.get("mine")))throw failure(403,"WORK_NOTE_ATTACHMENT_AUTHOR_ONLY");
        WorkNoteAttachment file=owned(noteId,id);
        if(!WorkNoteAttachment.QUARANTINED.equals(file.getScanStatus()))throw failure(409,"WORK_NOTE_ATTACHMENT_INSPECTION_CLOSED");
        if(!capacity.tryAcquire())throw failure(429,"WORK_NOTE_ATTACHMENT_SCANNER_BUSY");
        try {run(id);} finally {capacity.release();}
        return view(id);
    }
    private void inspectBestEffort(String id) {
        if(!capacity.tryAcquire())return;
        try {run(id);} catch(RuntimeException ignored) { } finally {capacity.release();}
    }
    private static final class Snapshot {
        String uploader,checksum,mediaType,filename;long revision,size;byte[] content;
    }
    /** Verifies, scans and records the outcome. A scanner or file problem leaves the file quarantined with the reason recorded. */
    private void run(String id) {
        Snapshot snapshot=reads.execute(status->{
            WorkNoteAttachment file=repository.find(id);if(file==null||!WorkNoteAttachment.QUARANTINED.equals(file.getScanStatus()))return null;
            Snapshot value=new Snapshot();value.uploader=file.getUploader();value.checksum=file.getChecksum();value.mediaType=file.getMediaType();
            value.revision=file.getRevision();value.size=file.getByteSize();value.content=file.getContent();value.filename=cipher.decrypt(file.getFilename(),id,file.getUploader(),FILENAME_FIELD);return value;
        });
        if(snapshot==null)return;
        String outcome;ClamavScanner.Outcome result=null;byte[] clear=null;
        try {
            if(!scanner.isConfigured())outcome="SCANNER_UNAVAILABLE";
            else {
                clear=cipher.decryptBytes(snapshot.content,id,snapshot.uploader,CONTENT_FIELD);
                if(clear.length!=snapshot.size||!CredentialService.checksum(clear).equals(snapshot.checksum))outcome="INTEGRITY_FAILED";
                else {
                    files.validate(snapshot.filename,snapshot.mediaType,clear);
                    try {result=scanner.scan(clear);outcome=result==ClamavScanner.Outcome.MALWARE_FOUND?"MALWARE_FOUND":"AV_PASSED";}
                    catch(CredentialFailure failure){outcome="SCANNER_UNAVAILABLE";}
                }
            }
        } catch(CredentialFailure failure){outcome="FILE_VALIDATION_FAILED";}
        catch(SensitiveDataException failure){outcome="INTEGRITY_FAILED";}
        finally {if(clear!=null)Arrays.fill(clear,(byte)0);Arrays.fill(snapshot.content,(byte)0);}
        final String finalOutcome=outcome;
        boolean released=Boolean.TRUE.equals(writes.execute(status->{
            WorkNoteAttachment file=repository.find(id);
            if(file==null||file.getRevision()!=snapshot.revision||!WorkNoteAttachment.QUARANTINED.equals(file.getScanStatus()))return false;
            if("AV_PASSED".equals(finalOutcome)){file.release();repository.flush();return true;}
            if("MALWARE_FOUND".equals(finalOutcome))file.reject();else file.inspected(finalOutcome);
            repository.flush();return false;
        }));
        if(released&&isImage(snapshot.mediaType)) {
            // Best effort after the CLEAN result is committed; a missing derivative is generated lazily by the first variant request.
            try {ensureDerivatives(id);} catch(RuntimeException ignored) { }
        }
    }

    /** Decrypted original or derivative for a reader who may see the note. The caller clears the body. */
    public Content download(Authentication auth,String noteId,String id,String variant) {
        String wanted=variant(variant);
        notes.detail(auth,noteId);
        WorkNoteAttachment probe=owned(noteId,id);
        if(!WorkNoteAttachment.CLEAN.equals(probe.getScanStatus()))
            throw failure(423,WorkNoteAttachment.REJECTED.equals(probe.getScanStatus())?"WORK_NOTE_ATTACHMENT_REJECTED":"WORK_NOTE_ATTACHMENT_QUARANTINED");
        byte[] clear=null;
        try {
            if(wanted!=null) {
                if(!isImage(probe.getMediaType()))throw failure(404,"WORK_NOTE_ATTACHMENT_DERIVATIVE_NOT_APPLICABLE");
                if(!ensureDerivatives(id))throw failure(404,"WORK_NOTE_ATTACHMENT_DERIVATIVE_UNAVAILABLE");
                return derivative(probe,wanted);
            }
            clear=cipher.decryptBytes(probe.getContent(),id,probe.getUploader(),CONTENT_FIELD);
            if(clear.length!=probe.getByteSize()||!CredentialService.checksum(clear).equals(probe.getChecksum()))throw failure(503,"WORK_NOTE_ATTACHMENT_INTEGRITY_FAILURE");
            Content result=new Content(probe.getMediaType(),cipher.decrypt(probe.getFilename(),id,probe.getUploader(),FILENAME_FIELD),clear);clear=null;return result;
        } catch(SensitiveDataException failure){throw failure(503,"WORK_NOTE_ATTACHMENT_INTEGRITY_FAILURE");}
        finally {if(clear!=null)Arrays.fill(clear,(byte)0);}
    }
    private WorkNoteAttachment owned(String noteId,String id) {
        if(id==null||!id.matches(UUID_PATTERN))throw failure(400,"INVALID_WORK_NOTE_IDENTIFIER");
        WorkNoteAttachment file=reads.execute(status->{WorkNoteAttachment value=repository.find(id);
            if(value!=null)value.getNoteId();return value;});
        if(file==null||!file.getNoteId().equals(noteId))throw failure(404,"WORK_NOTE_ATTACHMENT_NOT_FOUND");
        return file;
    }
    private static String variant(String value) {
        if(value==null||value.isEmpty())return null;
        if("thumbnail".equals(value))return ImageDerivativeService.THUMBNAIL;
        if("display".equals(value))return ImageDerivativeService.DISPLAY;
        throw failure(400,"INVALID_WORK_NOTE_ATTACHMENT_VARIANT");
    }

    private boolean complete(String id){return Boolean.TRUE.equals(reads.execute(status->derivatives.count(KIND,id)==2));}
    /** True when both variants exist afterwards. Idempotent: the unique (owner kind, owner ref, variant) key rejects a concurrent duplicate. */
    private boolean ensureDerivatives(String id) {
        if(complete(id))return true;
        try {return Boolean.TRUE.equals(writes.execute(status->createDerivatives(id)));}
        catch(ImageDerivativeService.Failure failure){return false;}
        catch(RuntimeException failure){if(complete(id))return true;throw failure;}
    }
    private boolean createDerivatives(String id) {
        WorkNoteAttachment file=repository.find(id);
        if(file==null||!WorkNoteAttachment.CLEAN.equals(file.getScanStatus())||!isImage(file.getMediaType()))return false;
        byte[] clear=null;
        try {
            clear=cipher.decryptBytes(file.getContent(),id,file.getUploader(),CONTENT_FIELD);
            if(clear.length!=file.getByteSize()||!CredentialService.checksum(clear).equals(file.getChecksum()))throw failure(503,"WORK_NOTE_ATTACHMENT_INTEGRITY_FAILURE");
            for(ImageDerivativeService.Derivative value:images.derive(clear,file.getMediaType())) {
                if(derivatives.find(KIND,id,value.variant)!=null)continue;
                derivatives.insert(new ImageDerivative(KIND,id,value.variant,value.mediaType,value.width,value.height,value.bytes.length,CredentialService.checksum(value.bytes),
                    cipher.encryptBytes(value.bytes,id,file.getUploader(),derivativeField(value.variant))));
                Arrays.fill(value.bytes,(byte)0);
            }
            return true;
        } catch(SensitiveDataException failure){throw failure(503,"WORK_NOTE_ATTACHMENT_INTEGRITY_FAILURE");}
        finally {if(clear!=null)Arrays.fill(clear,(byte)0);}
    }
    private static String derivativeField(String variant){return "workNoteAttachmentDerivative"+variant.substring(0,1)+variant.substring(1).toLowerCase(Locale.ROOT);}
    private Content derivative(WorkNoteAttachment file,String variant) {
        ImageDerivative row=reads.execute(status->derivatives.find(KIND,file.getAttachmentId(),variant));
        if(row==null)throw failure(404,"WORK_NOTE_ATTACHMENT_DERIVATIVE_UNAVAILABLE");
        byte[] clear=null;
        try {
            clear=cipher.decryptBytes(row.getContent(),file.getAttachmentId(),file.getUploader(),derivativeField(variant));
            if(clear.length!=row.getByteSize()||!CredentialService.checksum(clear).equals(row.getChecksum()))throw failure(503,"WORK_NOTE_ATTACHMENT_INTEGRITY_FAILURE");
            String extension="image/png".equals(row.getMediaType())?"png":"jpg";
            Content result=new Content(row.getMediaType(),variant.toLowerCase(Locale.ROOT)+"."+extension,clear);clear=null;return result;
        } catch(SensitiveDataException failure){throw failure(503,"WORK_NOTE_ATTACHMENT_INTEGRITY_FAILURE");}
        finally {if(clear!=null)Arrays.fill(clear,(byte)0);}
    }

    private interface Policy<T>{T get();}
    /** The shared validator reports credential codes; they are translated so that clients see work-note codes. */
    private <T> T policy(Policy<T> action) {
        try {return action.get();}
        catch(CredentialFailure failure){
            if(failure.getStatus()==413)throw failure(413,"WORK_NOTE_ATTACHMENT_TOO_LARGE");
            if(failure.getStatus()==503)throw failure(503,"WORK_NOTE_ATTACHMENT_POLICY_UNAVAILABLE");
            throw failure(400,"INVALID_WORK_NOTE_ATTACHMENT");
        }
    }
    private static WorkNoteFailure failure(int status,String code){return new WorkNoteFailure(status,code);}

    /** The caller writes the body and then calls {@link #clear()}. */
    public static final class Content {
        public final String mediaType,filename;private final byte[] body;
        private Content(String mediaType,String filename,byte[] body){this.mediaType=mediaType;this.filename=filename;this.body=body;}
        public byte[] body(){return body;}
        public void clear(){Arrays.fill(body,(byte)0);}
    }
}

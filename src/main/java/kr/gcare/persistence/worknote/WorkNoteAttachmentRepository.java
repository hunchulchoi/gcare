package kr.gcare.persistence.worknote;

import java.util.*;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

@Repository
public class WorkNoteAttachmentRepository {
    @PersistenceContext private EntityManager entityManager;
    public WorkNoteAttachment find(String id){return entityManager.find(WorkNoteAttachment.class,id);}
    public void insert(WorkNoteAttachment value){entityManager.persist(value);entityManager.flush();}
    public void flush(){entityManager.flush();}
    public long countByNote(String noteId) {
        return entityManager.createQuery("select count(a) from WorkNoteAttachment a where a.note.noteId=:note",Long.class).setParameter("note",noteId).getSingleResult();
    }
    public WorkNoteAttachment byRequest(String noteId,String key) {
        List<WorkNoteAttachment> rows=entityManager.createQuery("select a from WorkNoteAttachment a where a.note.noteId=:note and a.requestKey=:key",WorkNoteAttachment.class)
            .setParameter("note",noteId).setParameter("key",key).getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    /** Attachments of the given notes in upload order, grouped by note id. */
    public Map<String,List<WorkNoteAttachment>> byNotes(Collection<String> noteIds) {
        Map<String,List<WorkNoteAttachment>> result=new HashMap<>();
        if(noteIds.isEmpty())return result;
        for(WorkNoteAttachment a:entityManager.createQuery("select a from WorkNoteAttachment a where a.note.noteId in :notes order by a.createdAt asc, a.attachmentId asc",WorkNoteAttachment.class)
                .setParameter("notes",noteIds).getResultList()) {
            List<WorkNoteAttachment> list=result.get(a.getNoteId());if(list==null){list=new ArrayList<>();result.put(a.getNoteId(),list);}list.add(a);
        }
        return result;
    }
}

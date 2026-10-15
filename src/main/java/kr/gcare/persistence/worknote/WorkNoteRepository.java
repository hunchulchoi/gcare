package kr.gcare.persistence.worknote;

import java.util.List;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

@Repository
public class WorkNoteRepository {
    @PersistenceContext private EntityManager entityManager;
    public WorkNote find(String id){return entityManager.find(WorkNote.class,id);}
    public void insert(WorkNote note){entityManager.persist(note);entityManager.flush();}
    public WorkNote byRequest(String author,String key) {
        List<WorkNote> rows=entityManager.createQuery("select n from WorkNote n where n.authorMemberId=:author and n.requestKey=:key",WorkNote.class)
            .setParameter("author",author).setParameter("key",key).getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    public WorkNote linked(WorkNoteSubjectType type,String subjectId,String eventId) {
        List<WorkNote> rows=entityManager.createQuery("select n from WorkNote n where n.subjectType=:type and n.subjectId=:subject and n.linkedEventId=:event order by n.createdAt asc, n.noteId asc",WorkNote.class)
            .setParameter("type",type).setParameter("subject",subjectId).setParameter("event",eventId).setMaxResults(1).getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    /** Timeline of one case (caseKey not null) or one subject, limited to notes the reader may see unless all is true. */
    public List<WorkNote> timeline(String caseKey,WorkNoteSubjectType type,String subjectId,String reader,boolean all,int page,int size) {
        return query(WorkNote.class,"select n",caseKey,type,subjectId,reader,all," order by n.createdAt asc, n.noteId asc")
            .setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(String caseKey,WorkNoteSubjectType type,String subjectId,String reader,boolean all) {
        return query(Long.class,"select count(n)",caseKey,type,subjectId,reader,all,"").getSingleResult();
    }
    private <T> TypedQuery<T> query(Class<T> result,String select,String caseKey,WorkNoteSubjectType type,String subjectId,String reader,boolean all,String order) {
        String where=caseKey!=null?"n.caseKey=:caseKey":"n.subjectType=:type and n.subjectId=:subject";
        if(!all)where="("+where+") and (n.visibility=:visible or n.authorMemberId=:reader)";
        TypedQuery<T> q=entityManager.createQuery(select+" from WorkNote n where "+where+order,result);
        if(caseKey!=null)q.setParameter("caseKey",caseKey);else q.setParameter("type",type).setParameter("subject",subjectId);
        if(!all)q.setParameter("visible",WorkNoteVisibility.PUBLIC).setParameter("reader",reader);
        return q;
    }
}

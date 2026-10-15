package kr.gcare.persistence.calendar;

import java.util.*;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

/** Read-only availability queries for caregiver search. Intervals are [start,end) in epoch milliseconds, as in the confirmed-schedule overlap rule. */
@Repository
public class CaregiverSearchRepository {
    @PersistenceContext private EntityManager entityManager;
    /** Caregivers with a CONFIRMED match overlapping the period (same rule as MatchRequestRepository.hasConfirmedSchedule). */
    public Set<String> confirmedCaregivers(long start,long end) {
        return new HashSet<>(entityManager.createQuery("select distinct r.caregiverId from MatchRequest r where r.status='CONFIRMED' and r.careStartAt<:end and r.careEndAt>:start",String.class)
            .setParameter("start",start).setParameter("end",end).getResultList());
    }
    /** Non-archived AVAILABLE/BLOCKED slots of the given caregivers overlapping the period: (memberId, kind, startAt, endAt). */
    public List<Object[]> slots(Collection<String> members,long start,long end) {
        List<Object[]> result=new ArrayList<>();List<String> ids=new ArrayList<>(members);
        for(int from=0;from<ids.size();from+=500)
            result.addAll(entityManager.createQuery("select s.memberId,s.kind,s.startAt,s.endAt from CalendarSlot s where s.memberId in :ids and s.archivedAt is null and s.startAt<:end and s.endAt>:start",Object[].class)
                .setParameter("ids",ids.subList(from,Math.min(ids.size(),from+500))).setParameter("start",start).setParameter("end",end).getResultList());
        return result;
    }
}

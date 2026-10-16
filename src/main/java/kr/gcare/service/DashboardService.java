package kr.gcare.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.persistence.EntityManager;
import javax.persistence.PersistenceContext;
import javax.persistence.Query;
import javax.persistence.TemporalType;
import kr.gcare.persistence.notification.NotificationDispatch;
import kr.gcare.persistence.review.ReviewExpiryRepository;
import kr.gcare.persistence.review.ReviewExpirySearch;
import kr.gcare.security.MemberRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only status cards for the role service homes. The owner is always the authenticated member id passed by the caller.
 * A metric whose query fails is left out (logged without member data) so the page still renders.
 * Counting rules are listed in docs/krds-design-review.md.
 */
@Service
public class DashboardService {
    private static final Logger LOG = Logger.getLogger(DashboardService.class.getName());
    /** Same window the review-expiries screen defaults to: today through 90 days ahead. */
    static final int EXPIRY_WINDOW_DAYS = 90;
    @PersistenceContext private EntityManager em;
    private final Clock clock;
    private final ReviewExpiryRepository expiries;

    @Autowired public DashboardService(Clock clock, ReviewExpiryRepository expiries) { this.clock = clock; this.expiries = expiries; }

    @Transactional(readOnly = true)
    public List<DashboardCard> cardsFor(MemberRole role, String memberId) {
        List<DashboardCard> cards = new ArrayList<>();
        if (role == MemberRole.USER) user(cards, memberId);
        else if (role == MemberRole.CAREGIVER) caregiver(cards, memberId);
        else if (role == MemberRole.ADMIN) admin(cards);
        return cards;
    }

    private void user(List<DashboardCard> cards, String m) {
        long now = clock.millis();
        add(cards, () -> countCard("등록한 자녀", n("select count(c) from Child c where c.memberId=:m and c.archivedAt is null and c.writeStatus='COMPLETE'", "m", m),
            "돌봄 신청에 쓸 수 있는 자녀입니다.", "등록된 자녀가 없습니다. 먼저 자녀를 등록해 주세요.", "아이정보 관리", false));
        add(cards, () -> countCard("진행 중인 돌봄 수요", n("select count(d) from CareDemand d where d.memberId=:m and d.archivedAt is null and d.writeStatus='COMPLETE'"
            + " and (d.careEndAt is null or d.careEndAt>:nowAt)", "m", m, "nowAt", new Date(now)),
            "종료 전의 작성 완료된 수요입니다.", "진행 중인 수요가 없습니다.", "돌봄 수요 관리", false));
        add(cards, () -> countCard("돌보미 답변 대기", n("select count(r) from MatchRequest r where r.memberId=:m and r.status='REQUESTED'", "m", m),
            "돌보미의 승인·거절을 기다리는 요청입니다.", "답변을 기다리는 요청이 없습니다.", "신청 내역", false));
        add(cards, () -> countCard("확정된 돌봄 일정", n("select count(r) from MatchRequest r where r.memberId=:m and r.status='CONFIRMED' and r.careEndAt>:now", "m", m, "now", now),
            "아직 끝나지 않은 확정 돌봄입니다.", "예정된 확정 돌봄이 없습니다.", "신청 내역", false));
        add(cards, () -> countCard("만족도·후기 작성 필요", n("select count(r) from MatchRequest r where r.memberId=:m and r.status='CONFIRMED' and r.careEndAt<=:now"
            + " and not exists (select 1 from SatisfactionReview s where s.matchRequestId=r.matchRequestId)", "m", m, "now", now),
            "돌봄이 끝났지만 아직 후기를 남기지 않았습니다.", "작성할 후기가 없습니다.", "만족도·후기", true));
        add(cards, () -> countCard("처리 중인 바우처 청구", n("select count(v) from VoucherClaim v where v.memberId=:m and v.status in :s", "m", m, "s", Arrays.asList("SUBMITTED", "APPROVED")),
            "제출 또는 승인 상태로 지급을 기다리는 청구입니다.", "처리 중인 청구가 없습니다.", "바우처 청구", false));
    }

    private void caregiver(List<DashboardCard> cards, String m) {
        long now = clock.millis();
        long todayStart = LocalDate.now(clock).atStartOfDay(clock.getZone()).toInstant().toEpochMilli();
        add(cards, () -> profileCard(m));
        add(cards, () -> countCard("제출한 증빙", n("select count(c) from CredentialDoc c where c.working.memberId=:m and c.archivedAt is null", "m", m),
            "보관 중이 아닌 증빙 파일 수입니다.", "제출한 증빙이 없습니다.", "증빙 관리", false));
        add(cards, () -> countCard("오늘 이후 가능 일정", n("select count(s) from CalendarSlot s where s.memberId=:m and s.kind='AVAILABLE' and s.archivedAt is null and s.endAt>:from", "m", m, "from", todayStart),
            "오늘부터 매칭에 쓰이는 활동 가능 일정입니다.", "등록된 가능 일정이 없습니다. 일정을 등록해 주세요.", "일정 캘린더", false));
        add(cards, () -> countCard("내 답변 대기 요청", n("select count(r) from MatchRequest r where r.caregiverId=:m and r.status='REQUESTED'", "m", m),
            "승인 또는 거절이 필요한 요청입니다.", "답변할 요청이 없습니다.", "받은 신청", true));
        add(cards, () -> countCard("활동 실적 등록 필요", n("select count(r) from MatchRequest r where r.caregiverId=:m and r.status='CONFIRMED' and r.careEndAt<=:now"
            + " and not exists (select 1 from ActivityReport a where a.matchRequestId=r.matchRequestId)", "m", m, "now", now),
            "돌봄이 끝났지만 실적을 등록하지 않았습니다.", "등록할 실적이 없습니다.", "활동 실적", true));
    }

    private void admin(List<DashboardCard> cards) {
        long now = clock.millis();
        add(cards, () -> countCard("심사 대기 제출본", n("select count(s) from CaregiverProfileRevision s where s.submissionNo=(select max(x.submissionNo) from CaregiverProfileRevision x where x.working=s.working)"
            + " and not exists (select 1 from ReviewDecision d where d.submission=s)"),
            "돌보미별 최신 제출본 중 심사 결정이 아직 없는 건입니다.", "심사를 기다리는 제출본이 없습니다.", "돌보미 심사", true));
        add(cards, () -> {
            LocalDate today = LocalDate.now(clock);
            long total = expiries.count(new ReviewExpirySearch("", today.toString(), today.plusDays(EXPIRY_WINDOW_DAYS).toString(), "validTo,asc", ""));
            return countCard("만료 예정 승인", total, "오늘부터 " + EXPIRY_WINDOW_DAYS + "일 이내에 끝나는 현재 승인 항목입니다.", EXPIRY_WINDOW_DAYS + "일 이내 만료 예정 승인이 없습니다.", "심사 만료자", true);
        });
        add(cards, () -> countCard("진행 중인 매칭 요청", n("select count(r) from MatchRequest r where r.status in :s", "s", Arrays.asList("REQUESTED", "APPROVED")),
            "돌보미 답변 또는 양측 확정을 기다리는 요청입니다.", "진행 중인 요청이 없습니다.", "매칭 내역", false));
        add(cards, () -> countCard("실적·후기 불일치", n("select count(r) from MatchRequest r where r.status='CONFIRMED' and r.careEndAt<=:now and exists ("
            + "select 1 from ActivityReport a, SatisfactionReview s where a.matchRequestId=r.matchRequestId and s.matchRequestId=r.matchRequestId"
            + " and ((a.activityFlag='INACTIVE' and s.usageFlag='USED') or (a.activityFlag='ACTIVE' and s.usageFlag='UNUSED')))", "now", now),
            "활동 실적과 이용 여부가 서로 맞지 않아 확인이 필요한 건입니다.", "확인할 불일치가 없습니다.", "활동 실적·만족도·후기", true));
        add(cards, () -> {
            long submitted = n("select count(v) from VoucherClaim v where v.status='SUBMITTED'");
            long approved = n("select count(v) from VoucherClaim v where v.status='APPROVED'");
            return countCard("바우처 청구 처리 대기", submitted + approved, "심사 대기 " + submitted + "건 · 지급 대기 " + approved + "건", "처리할 청구가 없습니다.", "바우처 청구 현황", true);
        });
        add(cards, () -> countCard("알림 발송 실패", n("select count(d) from NotificationDispatch d where d.status in :s", "s", Arrays.asList(NotificationDispatch.FAILED, NotificationDispatch.GIVEN_UP)),
            "발송에 실패했거나 재시도를 중단한 알림입니다.", "발송 실패 건이 없습니다.", "알림 발송 이력", true));
    }

    /** Review state of the latest profile submission, from the latest decision of each reviewed item. */
    private DashboardCard profileCard(String m) {
        long submissions = n("select count(s) from CaregiverProfileRevision s where s.working.memberId=:m", "m", m);
        String state, hint;
        boolean attention = true;
        if (submissions == 0) {
            boolean started = n("select count(w) from CaregiverProfileWorking w where w.memberId=:m", "m", m) > 0;
            state = started ? "작성 중" : "작성 전";
            hint = "프로필을 작성해 심사를 제출해 주세요.";
        } else {
            @SuppressWarnings("unchecked") List<String> results = em.createQuery("select d.result from ReviewDecision d where d.submission.working.memberId=:m"
                + " and d.submission.submissionNo=(select max(s.submissionNo) from CaregiverProfileRevision s where s.working.memberId=:m)"
                + " and d.decisionNo=(select max(x.decisionNo) from ReviewDecision x where x.submission=d.submission and x.itemKey=d.itemKey)")
                .setParameter("m", m).getResultList();
            if (results.isEmpty()) { state = "심사 중"; attention = false; hint = "제출한 프로필의 심사 결과를 기다리고 있습니다."; }
            else if (results.contains("REJECT")) { state = "반려"; hint = "반려 사유를 확인하고 프로필을 고쳐 다시 제출해 주세요."; }
            else if (results.contains("SUPPLEMENT")) { state = "보완 요청"; hint = "보완 사유를 확인하고 다시 제출해 주세요."; }
            else { state = "승인"; attention = false; hint = "최신 제출본의 심사 항목이 모두 승인되었습니다."; }
        }
        return new DashboardCard("프로필 심사 상태", state, hint, "프로필·심사", attention, false);
    }

    private DashboardCard countCard(String label, long count, String hint, String emptyHint, String menu, boolean attentionWhenPositive) {
        return new DashboardCard(label, count + "건", count == 0 ? emptyHint : hint, menu, attentionWhenPositive && count > 0, count == 0);
    }

    private long n(String jpql, Object... params) {
        Query q = em.createQuery(jpql);
        for (int i = 0; i < params.length; i += 2) {
            if (params[i + 1] instanceof Date) q.setParameter((String) params[i], (Date) params[i + 1], TemporalType.TIMESTAMP);
            else q.setParameter((String) params[i], params[i + 1]);
        }
        return ((Number) q.getSingleResult()).longValue();
    }

    private void add(List<DashboardCard> cards, Callable<DashboardCard> metric) {
        try { cards.add(metric.call()); }
        catch (Exception failure) { LOG.log(Level.WARNING, "dashboard metric omitted: {0}", failure.getClass().getSimpleName()); }
    }
}

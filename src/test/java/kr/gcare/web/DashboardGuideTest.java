package kr.gcare.web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.gcare.security.MemberRole;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** The dashboard summary and the 다음 할 일 target are derived from the status cards, so they never contradict them. */
public class DashboardGuideTest {
    private static final Map<String, String> LINKS = new HashMap<>();
    static {
        LINKS.put("아이정보 관리", "/user/children"); LINKS.put("돌봄 수요 관리", "/user/care-demands"); LINKS.put("돌보미 찾기", "/user/caregivers");
        LINKS.put("신청 내역", "/user/match-requests"); LINKS.put("만족도·후기", "/user/satisfaction-reviews");
        LINKS.put("일정 캘린더", "/caregiver/calendar");
    }

    private static Map<String, Object> card(String label, String value, boolean attention, String path) {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("label", label); card.put("value", value); card.put("attention", attention); card.put("empty", value.startsWith("0")); card.put("path", path);
        return card;
    }
    /** User cards in the order DashboardService produces them. */
    private static List<Map<String, Object>> user(int children, int demands, int waiting, int confirmed, int review) {
        List<Map<String, Object>> cards = new ArrayList<>();
        cards.add(card("등록한 자녀", children + "건", false, "/user/children"));
        cards.add(card("진행 중인 돌봄 수요", demands + "건", false, "/user/care-demands"));
        cards.add(card("돌보미 답변 대기", waiting + "건", false, "/user/match-requests"));
        cards.add(card("확정된 돌봄 일정", confirmed + "건", false, "/user/match-requests"));
        cards.add(card("만족도·후기 작성 필요", review + "건", review > 0, "/user/satisfaction-reviews"));
        cards.add(card("처리 중인 바우처 청구", "0건", false, "/user/voucher-claims"));
        return cards;
    }

    @Test public void actionableItemsAreListedFirst() {
        assertEquals("지금 처리할 일: 만족도·후기 작성 필요 2건", DashboardGuide.summary(MemberRole.USER, user(1, 1, 0, 0, 2)));
        List<Map<String, Object>> many = new ArrayList<>(user(1, 1, 1, 0, 2));
        many.add(card("추가 항목", "1건", true, "/x")); many.add(card("또 다른 항목", "3건", true, "/y")); many.add(card("마지막 항목", "1건", true, "/z"));
        assertEquals("지금 처리할 일: 만족도·후기 작성 필요 2건, 추가 항목 1건, 또 다른 항목 3건 외 1개", DashboardGuide.summary(MemberRole.USER, many));
    }

    @Test public void waitingOnTheCaregiverIsNotReportedAsNothingToDo() {
        assertEquals("돌보미의 답변을 기다리는 요청이 1건 있습니다.", DashboardGuide.summary(MemberRole.USER, user(1, 1, 1, 0, 0)));
    }

    @Test public void onlyWhenNothingIsPendingOrWaitingItSaysNoWork() {
        assertEquals("지금 처리할 일이 없습니다.", DashboardGuide.summary(MemberRole.USER, user(0, 0, 0, 0, 0)));
        assertEquals("지금 처리할 일이 없습니다.", DashboardGuide.summary(MemberRole.USER, user(1, 1, 0, 1, 0)));
        assertNull(DashboardGuide.summary(MemberRole.USER, Collections.<Map<String, Object>>emptyList()));
    }

    @Test public void caregiverWaitingOnReviewIsNamed() {
        List<Map<String, Object>> cards = new ArrayList<>();
        cards.add(card("프로필 심사 상태", "심사 중", false, "/caregiver/profile"));
        cards.add(card("내 답변 대기 요청", "0건", false, "/caregiver/match-requests"));
        assertEquals("제출한 프로필의 심사 결과를 기다리고 있습니다.", DashboardGuide.summary(MemberRole.CAREGIVER, cards));
    }

    @Test public void nextStepFollowsTheFirstMissingStep() {
        assertEquals("아이정보 등록|/user/children", step(DashboardGuide.nextStep(MemberRole.USER, user(0, 0, 0, 0, 0), LINKS)));
        assertEquals("돌봄 수요 등록|/user/care-demands", step(DashboardGuide.nextStep(MemberRole.USER, user(1, 0, 0, 0, 0), LINKS)));
        assertEquals("돌보미 찾기|/user/caregivers", step(DashboardGuide.nextStep(MemberRole.USER, user(1, 1, 0, 0, 0), LINKS)));
        assertEquals("신청 내역 확인|/user/match-requests", step(DashboardGuide.nextStep(MemberRole.USER, user(1, 1, 1, 0, 0), LINKS)));
    }

    @Test public void endedConfirmedCareWithoutReviewComesFirstAndNothingLeftMeansNoButton() {
        assertEquals("만족도·후기 작성|/user/satisfaction-reviews", step(DashboardGuide.nextStep(MemberRole.USER, user(0, 0, 0, 0, 1), LINKS)));
        assertNull(DashboardGuide.nextStep(MemberRole.USER, user(1, 1, 0, 1, 0), LINKS));
        assertNull(DashboardGuide.nextStep(MemberRole.USER, Collections.<Map<String, Object>>emptyList(), LINKS));
    }

    @Test public void caregiverAndAdminPointAtTheirFirstActionableCard() {
        List<Map<String, Object>> cards = new ArrayList<>();
        cards.add(card("프로필 심사 상태", "보완 요청", true, "/caregiver/profile"));
        cards.add(card("오늘 이후 가능 일정", "0건", false, "/caregiver/calendar"));
        assertEquals("프로필 심사 상태 확인|/caregiver/profile", step(DashboardGuide.nextStep(MemberRole.CAREGIVER, cards, LINKS)));
        cards.set(0, card("프로필 심사 상태", "승인", false, "/caregiver/profile"));
        assertEquals("일정 등록|/caregiver/calendar", step(DashboardGuide.nextStep(MemberRole.CAREGIVER, cards, LINKS)));
        List<Map<String, Object>> admin = new ArrayList<>();
        admin.add(card("심사 대기 제출본", "3건", true, "/admin/profile-submissions"));
        assertEquals("심사 대기 제출본 확인|/admin/profile-submissions", step(DashboardGuide.nextStep(MemberRole.ADMIN, admin, LINKS)));
    }

    private static String step(Map<String, String> step) { return step == null ? null : step.get("label") + "|" + step.get("path"); }
}

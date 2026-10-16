package kr.gcare.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.gcare.security.MemberRole;

/**
 * Text derived from the dashboard status cards: the one-line summary and the 다음 할 일 target. Both read the same
 * cards the page shows, so the summary cannot say "nothing to do" next to a card that is waiting on someone.
 * Cards are matched by their label (the labels DashboardService produces).
 */
final class DashboardGuide {
    private static final int LISTED = 3;
    private static final Pattern COUNT = Pattern.compile("^(\\d+)건$");

    private DashboardGuide() {}

    /** Actionable items first, then what is waiting on someone else, otherwise "nothing to do"; null when there are no cards. */
    static String summary(MemberRole role, List<Map<String, Object>> cards) {
        if (cards.isEmpty()) return null;
        List<String> pending = new ArrayList<>();
        for (Map<String, Object> card : cards) if (Boolean.TRUE.equals(card.get("attention"))) pending.add(card.get("label") + " " + card.get("value"));
        if (!pending.isEmpty()) {
            StringBuilder text = new StringBuilder("지금 처리할 일: ");
            for (int i = 0; i < pending.size() && i < LISTED; i++) text.append(i > 0 ? ", " : "").append(pending.get(i));
            if (pending.size() > LISTED) text.append(" 외 ").append(pending.size() - LISTED).append("개");
            return text.toString();
        }
        if (role == MemberRole.USER) {
            Long waiting = count(cards, "돌보미 답변 대기");
            if (waiting != null && waiting > 0) return "돌보미의 답변을 기다리는 요청이 " + waiting + "건 있습니다.";
        }
        if (role == MemberRole.CAREGIVER) {
            Map<String, Object> profile = find(cards, "프로필 심사 상태");
            if (profile != null && "심사 중".equals(profile.get("value"))) return "제출한 프로필의 심사 결과를 기다리고 있습니다.";
        }
        return "지금 처리할 일이 없습니다.";
    }

    /** The first relevant step as {label, path}, or null when nothing is left to point at. */
    static Map<String, String> nextStep(MemberRole role, List<Map<String, Object>> cards, Map<String, String> links) {
        if (cards.isEmpty()) return null;
        if (role == MemberRole.USER) return userStep(cards, links);
        for (Map<String, Object> card : cards) {
            if (Boolean.TRUE.equals(card.get("attention"))) return step(card.get("label") + " 확인", (String) card.get("path"));
        }
        if (role == MemberRole.CAREGIVER && Long.valueOf(0).equals(count(cards, "오늘 이후 가능 일정"))) return step("일정 등록", links.get("일정 캘린더"));
        return null;
    }

    private static Map<String, String> userStep(List<Map<String, Object>> cards, Map<String, String> links) {
        Long review = count(cards, "만족도·후기 작성 필요"), children = count(cards, "등록한 자녀"), demands = count(cards, "진행 중인 돌봄 수요");
        Long waiting = count(cards, "돌보미 답변 대기"), confirmed = count(cards, "확정된 돌봄 일정");
        if (review != null && review > 0) return step("만족도·후기 작성", links.get("만족도·후기"));
        if (Long.valueOf(0).equals(children)) return step("아이정보 등록", links.get("아이정보 관리"));
        if (Long.valueOf(0).equals(demands)) return step("돌봄 수요 등록", links.get("돌봄 수요 관리"));
        if (Long.valueOf(0).equals(waiting) && Long.valueOf(0).equals(confirmed)) return step("돌보미 찾기", links.get("돌보미 찾기"));
        if (waiting != null && waiting > 0) return step("신청 내역 확인", links.get("신청 내역"));
        return null;
    }

    private static Map<String, String> step(String label, String path) {
        if (path == null) return null;
        Map<String, String> step = new LinkedHashMap<>();
        step.put("label", label); step.put("path", path);
        return step;
    }

    private static Map<String, Object> find(List<Map<String, Object>> cards, String label) {
        for (Map<String, Object> card : cards) if (label.equals(card.get("label"))) return card;
        return null;
    }

    /** The number in a "N건" card value; null when the card is missing or its value is not a count. */
    private static Long count(List<Map<String, Object>> cards, String label) {
        Map<String, Object> card = find(cards, label);
        if (card == null) return null;
        Matcher match = COUNT.matcher(String.valueOf(card.get("value")));
        return match.matches() ? Long.valueOf(match.group(1)) : null;
    }
}

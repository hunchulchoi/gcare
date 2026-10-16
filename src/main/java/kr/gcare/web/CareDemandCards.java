package kr.gcare.web;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import kr.gcare.support.CodeLabels;

/**
 * Card text for the care demand list: title is the care type label and the date range, meta is the region label,
 * name is the care type and start day (the accessible name of the 수정 button). Shows labels, never stored codes.
 * Times are shown in Seoul time. The client builds the same text in care-demands.js (demandCard) when it refreshes the list.
 */
final class CareDemandCards {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private CareDemandCards() {}

    static Map<String, Object> of(Map<String, Object> demand) {
        String code = (String) demand.get("careType");
        String type = code == null || code.isEmpty() ? "돌봄 유형 미입력" : CodeLabels.label("careType", code);
        LocalDateTime start = time(demand.get("careStartAt")), end = time(demand.get("careEndAt"));
        String range = "일정 미입력";
        if (start != null && end != null) {
            range = day(start).equals(day(end)) && start.getYear() == end.getYear()
                ? day(start) + " " + clock(start) + "–" + clock(end)
                : day(start) + " " + clock(start) + " – " + day(end) + " " + clock(end);
        } else if (start != null) range = day(start) + " " + clock(start) + " 시작";
        else if (end != null) range = day(end) + " " + clock(end) + " 종료";
        String region = (String) demand.get("regionCode");
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("demandId", demand.get("demandId"));
        card.put("writeStatus", demand.get("writeStatus"));
        card.put("title", type + " · " + range);
        card.put("meta", region == null || region.isEmpty() ? "지역 미입력" : CodeLabels.label("region", region));
        card.put("name", start == null ? type : type + " " + day(start));
        return card;
    }

    private static LocalDateTime time(Object epochMillis) {
        return epochMillis instanceof Number ? LocalDateTime.ofInstant(Instant.ofEpochMilli(((Number) epochMillis).longValue()), SEOUL) : null;
    }
    private static String day(LocalDateTime value) { return value.getMonthValue() + "월 " + value.getDayOfMonth() + "일"; }
    private static String clock(LocalDateTime value) { return String.format("%02d:%02d", value.getHour(), value.getMinute()); }
}

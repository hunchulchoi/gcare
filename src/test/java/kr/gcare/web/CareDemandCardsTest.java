package kr.gcare.web;

import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** Server-rendered demand card text must match the client-refreshed cards (care-demands.js demandCard). */
public class CareDemandCardsTest {
    private static final long TWO_THIRTY_ONE_START = 1893456000000L; // 2030-01-01 09:00 Asia/Seoul

    private Map<String, Object> demand(String type, String region, Long start, Long end) {
        Map<String, Object> row = new HashMap<>();
        row.put("demandId", "d1"); row.put("writeStatus", "COMPLETE");
        row.put("careType", type); row.put("regionCode", region); row.put("careStartAt", start); row.put("careEndAt", end);
        return row;
    }

    @Test public void titleIsCareTypeLabelAndSameDayRangeInSeoulTime() {
        Map<String, Object> card = CareDemandCards.of(demand("AFTER_SCHOOL", "SEOUL-GN", TWO_THIRTY_ONE_START, TWO_THIRTY_ONE_START + 3 * 3600_000L));
        assertEquals("방과후 돌봄 · 1월 1일 09:00–12:00", card.get("title"));
        assertEquals("서울 강남구", card.get("meta"));
        assertEquals("방과후 돌봄 1월 1일", card.get("name"));
        assertEquals("d1", card.get("demandId"));
        assertEquals("COMPLETE", card.get("writeStatus"));
    }

    @Test public void rangeOverSeveralDaysNamesBothDays() {
        Map<String, Object> card = CareDemandCards.of(demand("INFANT", "SEOUL-SC", TWO_THIRTY_ONE_START, TWO_THIRTY_ONE_START + 33 * 3600_000L));
        assertEquals("영아 종일제 돌봄 · 1월 1일 09:00 – 1월 2일 18:00", card.get("title"));
    }

    @Test public void missingDataIsNamedAndRawCodesNeverAppear() {
        Map<String, Object> empty = CareDemandCards.of(demand(null, null, null, null));
        assertEquals("돌봄 유형 미입력 · 일정 미입력", empty.get("title"));
        assertEquals("지역 미입력", empty.get("meta"));
        assertEquals("돌봄 유형 미입력", empty.get("name"));
        Map<String, Object> startOnly = CareDemandCards.of(demand("AFTER_SCHOOL", "SEOUL-GN", TWO_THIRTY_ONE_START, null));
        assertEquals("방과후 돌봄 · 1월 1일 09:00 시작", startOnly.get("title"));
        assertFalse(startOnly.toString().contains("AFTER_SCHOOL") || startOnly.toString().contains("SEOUL-GN"));
    }
}

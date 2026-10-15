package kr.gcare.support;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Korean labels for stored region and care type codes used by server-side exports. It mirrors the interim
 * screen catalog in src/main/frontend/code-labels.js (CodeLabelsTest keeps both in sync). Unknown codes are
 * returned as stored.
 */
public final class CodeLabels {
    private static final Map<String, Map<String, String>> GROUPS = new LinkedHashMap<>();
    static {
        Map<String, String> region = new LinkedHashMap<>();
        region.put("SEOUL-GN", "서울 강남구"); region.put("SEOUL-SC", "서울 서초구"); region.put("SEOUL-SP", "서울 송파구");
        region.put("SEOUL-MP", "서울 마포구"); region.put("GYEONGGI-SN", "경기 성남시"); region.put("GYEONGGI-YI", "경기 용인시");
        region.put("GYEONGGI-GY", "경기 고양시"); region.put("INCHEON-NAM", "인천 남동구");
        Map<String, String> careType = new LinkedHashMap<>();
        careType.put("ONE_TO_ONE", "시간제 1:1 돌봄"); careType.put("AFTER_SCHOOL", "방과후 돌봄");
        careType.put("INFANT", "영아 종일제 돌봄"); careType.put("SICK_CHILD", "질병감염아동 돌봄");
        GROUPS.put("region", Collections.unmodifiableMap(region));
        GROUPS.put("careType", Collections.unmodifiableMap(careType));
    }

    private CodeLabels() {}

    public static Map<String, String> labels(String group) {
        Map<String, String> labels = GROUPS.get(group);
        return labels == null ? Collections.<String, String>emptyMap() : labels;
    }

    public static String label(String group, String code) {
        if (code == null || code.isEmpty()) return "(미지정)";
        String label = labels(group).get(code);
        return label == null ? code : label;
    }
}

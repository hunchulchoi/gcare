package kr.gcare.support;

import static org.junit.Assert.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/** Server-side labels (CSV exports) must read the same as the screen catalog in code-labels.js. */
public class CodeLabelsTest {
    @Test public void knownCodesReadAsKoreanAndUnknownOrEmptyStayVisible() {
        assertEquals("서울 강남구", CodeLabels.label("region", "SEOUL-GN"));
        assertEquals("방과후 돌봄", CodeLabels.label("careType", "AFTER_SCHOOL"));
        assertEquals("BUSAN-HU", CodeLabels.label("region", "BUSAN-HU"));
        assertEquals("(미지정)", CodeLabels.label("region", null));
    }

    @Test public void regionAndCareTypeMatchTheScreenCatalog() throws Exception {
        String js = new String(Files.readAllBytes(Paths.get("src/main/frontend/code-labels.js")), StandardCharsets.UTF_8);
        for (String group : new String[] {"region", "careType"}) {
            Matcher block = Pattern.compile("\\n  " + group + ": \\{(.*?)\\n?\\s*\\},", Pattern.DOTALL).matcher(js);
            if (!block.find()) throw new AssertionError("group " + group + " not found in code-labels.js");
            Map<String, String> screen = new LinkedHashMap<>();
            Matcher entry = Pattern.compile("'?([A-Z][A-Z0-9_-]*)'?: '([^']+)'").matcher(block.group(1));
            while (entry.find()) screen.put(entry.group(1), entry.group(2));
            assertEquals(group, screen, CodeLabels.labels(group));
        }
    }
}

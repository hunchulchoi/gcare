package kr.gcare.service;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class MemberLabelsTest {
    @Test public void masksAllButTheFirstCharacter() {
        assertEquals("김○○ 돌보미", MemberLabels.label("김철수", "돌보미", 3));
        assertEquals("박○○ 이용자", MemberLabels.label(" 박민수 ", "이용자", 1));
        assertEquals("A○○ 돌보미", MemberLabels.label("Alice", "돌보미", 1));
    }

    @Test public void fallsBackToAnOrderingLabelWhenNoNameIsKnown() {
        assertEquals("돌보미 4", MemberLabels.label(null, "돌보미", 4));
        assertEquals("이용자 2", MemberLabels.label("  ", "이용자", 2));
    }
}

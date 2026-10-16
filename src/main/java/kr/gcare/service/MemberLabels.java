package kr.gcare.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import kr.gcare.security.MemberDirectory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Display labels for the other party in lists (ICARE-19/25). Interim masking rule: the first character of the account display name plus "○○"
 * and a role suffix, e.g. "김○○ 돌보미". Without a known name the label is an ordering label such as "돌보미 3". Member IDs are never used as labels.
 */
@Service @Transactional(readOnly = true)
public class MemberLabels {
    private static final String MASK = "○○";
    private final MemberDirectory directory;

    @Autowired public MemberLabels(MemberDirectory directory) { this.directory = directory; }

    /** Masked label for a display name, or "{suffix} {ordinal}" when the name is empty. */
    public static String label(String displayName, String suffix, int ordinal) {
        String name = displayName == null ? "" : displayName.trim();
        if (name.isEmpty()) return suffix + " " + ordinal;
        return name.substring(0, name.offsetByCodePoints(0, 1)) + MASK + " " + suffix;
    }

    /** Display names by member ID for the given members (unknown IDs are absent). */
    public Map<String, String> names(Collection<String> memberIds) {
        Map<String, String> result = new HashMap<>();
        if (memberIds.isEmpty()) return result;
        for (MemberDirectory.Entry entry : directory.findAll(memberIds).values()) result.put(entry.getMemberId(), entry.getDisplayName());
        return result;
    }

    /** IDs of USER and CAREGIVER members whose display name contains {@code query} (administrator search). */
    public java.util.Set<String> idsByName(String query) {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (kr.gcare.security.MemberRole role : new kr.gcare.security.MemberRole[] {kr.gcare.security.MemberRole.USER, kr.gcare.security.MemberRole.CAREGIVER})
            for (MemberDirectory.Entry entry : directory.search(role, query)) ids.add(entry.getMemberId());
        return ids;
    }
}

package kr.gcare.security;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read-only lookup of registered members (display name, roles, enabled state) for administrator screens.
 * The default implementation reads the interim local accounts; the platform SSO adapter will provide another
 * implementation once its member source is specified. Implementations must not expose contact details.
 */
public interface MemberDirectory {
    /** One registered member. */
    final class Entry {
        private final String memberId, displayName;
        private final Set<MemberRole> roles;
        private final boolean enabled;

        public Entry(String memberId, String displayName, Set<MemberRole> roles, boolean enabled) {
            this.memberId = memberId;
            this.displayName = displayName;
            EnumSet<MemberRole> copy = EnumSet.noneOf(MemberRole.class);
            if (roles != null) copy.addAll(roles);
            this.roles = Collections.unmodifiableSet(copy);
            this.enabled = enabled;
        }

        public String getMemberId() { return memberId; }
        public String getDisplayName() { return displayName; }
        public Set<MemberRole> getRoles() { return roles; }
        public boolean isEnabled() { return enabled; }
    }

    /** The member, or null when the directory does not know the ID. */
    Entry find(String memberId);

    /** Batch lookup keyed by member ID; unknown IDs are absent. */
    Map<String, Entry> findAll(Collection<String> memberIds);

    /**
     * Members holding {@code role} whose display name contains {@code query} (case-insensitive) or whose member ID
     * starts with it. An empty query returns every member with the role. {@code query} is literal text, not a pattern.
     */
    List<Entry> search(MemberRole role, String query);
}

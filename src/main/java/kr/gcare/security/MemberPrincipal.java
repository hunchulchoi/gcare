package kr.gcare.security;

import java.io.Serializable;
import java.security.Principal;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

public final class MemberPrincipal implements Principal, Serializable {
    private static final long serialVersionUID = 1L;
    private final String memberId;
    private final String displayName;
    private final Set<MemberRole> roles;

    public MemberPrincipal(String memberId, String displayName, Set<MemberRole> roles) {
        if (memberId == null || memberId.trim().isEmpty() || !memberId.equals(memberId.trim())) {
            throw new IllegalArgumentException("Canonical member ID is required");
        }
        if (displayName == null || roles == null || roles.contains(null)) {
            throw new IllegalArgumentException("Display name and known roles are required");
        }
        this.memberId = memberId;
        this.displayName = displayName;
        EnumSet<MemberRole> copy = EnumSet.noneOf(MemberRole.class);
        copy.addAll(roles);
        this.roles = Collections.unmodifiableSet(copy);
    }

    @Override public String getName() { return memberId; }
    public String getMemberId() { return memberId; }
    public String getDisplayName() { return displayName; }
    public Set<MemberRole> getRoles() { return roles; }
}

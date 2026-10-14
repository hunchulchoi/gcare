package kr.gcare.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

public class AccessPolicy {
    public boolean isMember(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof MemberPrincipal)) {
            return false;
        }
        MemberPrincipal principal = (MemberPrincipal) authentication.getPrincipal();
        for (MemberRole role : principal.getRoles()) {
            if (hasAuthority(authentication, role)) return true;
        }
        return false;
    }

    public boolean hasRole(Authentication authentication, String role) {
        if (!isMember(authentication)) return false;
        MemberPrincipal principal = (MemberPrincipal) authentication.getPrincipal();
        for (MemberRole memberRole : principal.getRoles()) {
            if (memberRole.name().equals(role) && hasAuthority(authentication, memberRole)) return true;
        }
        return false;
    }

    public boolean canManageOwned(Authentication authentication, MemberRole role, String persistedOwnerId) {
        if (!isMember(authentication) || role == null || persistedOwnerId == null
                || persistedOwnerId.trim().isEmpty()) return false;
        if (hasRole(authentication, "ADMIN")) return true;
        MemberPrincipal principal = (MemberPrincipal) authentication.getPrincipal();
        return hasRole(authentication, role.name()) && principal.getMemberId().equals(persistedOwnerId);
    }

    private boolean hasAuthority(Authentication authentication, MemberRole role) {
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if (("ROLE_" + role.name()).equals(authority.getAuthority())) return true;
        }
        return false;
    }
}

package kr.gcare.security;

import java.util.Collections;
import java.util.EnumSet;
import org.junit.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;

public class AccessPolicyTest {
    private final AccessPolicy policy = new AccessPolicy();

    @Test public void knownRolesRequireMatchingTrustedPrincipalAndAuthority() {
        Authentication user = member("member-1", "이용자", MemberRole.USER);
        assertTrue(policy.isMember(user));
        assertTrue(policy.hasRole(user, "USER"));
        assertFalse(policy.hasRole(user, "ADMIN"));
        assertFalse(policy.hasRole(user, "UNKNOWN"));
    }

    @Test public void arbitraryPrincipalCannotGainRoleFromAuthorityAlone() {
        Authentication forged = new UsernamePasswordAuthenticationToken("member-1", null,
            Collections.singletonList(new SimpleGrantedAuthority("ROLE_ADMIN")));
        assertFalse(policy.isMember(forged));
        assertFalse(policy.hasRole(forged, "ADMIN"));
        assertFalse(policy.canManageOwned(forged, MemberRole.USER, "member-1"));
    }

    @Test public void identityIsCanonicalIdAndNeverDisplayName() {
        Authentication user = member("member-1", "member-2", MemberRole.USER);
        assertTrue(policy.canManageOwned(user, MemberRole.USER, "member-1"));
        assertFalse(policy.canManageOwned(user, MemberRole.USER, "member-2"));
    }

    @Test public void caregiverCannotManageUserOwnedDataByIdAlone() {
        Authentication caregiver = member("member-1", "돌보미", MemberRole.CAREGIVER);
        assertFalse(policy.canManageOwned(caregiver, MemberRole.USER, "member-1"));
        assertTrue(policy.canManageOwned(caregiver, MemberRole.CAREGIVER, "member-1"));
    }

    @Test public void adminCanManageKnownResourcesButNotMissingOwner() {
        Authentication admin = member("admin-1", "관리자", MemberRole.ADMIN);
        assertTrue(policy.canManageOwned(admin, MemberRole.USER, "member-2"));
        assertFalse(policy.canManageOwned(admin, MemberRole.USER, null));
        assertFalse(policy.canManageOwned(admin, MemberRole.USER, ""));
    }

    @Test public void anonymousUnauthenticatedAndUnmappedActorsFailClosed() {
        assertFalse(policy.isMember(null));
        assertFalse(policy.isMember(new UsernamePasswordAuthenticationToken(
            new MemberPrincipal("member-1", "이용자", EnumSet.of(MemberRole.USER)), null)));
        assertFalse(policy.isMember(member("member-1", "이용자")));
    }

    @Test public void mismatchedTokenAuthoritiesCannotEscalatePrincipal() {
        MemberPrincipal principal = new MemberPrincipal("member-1", "이용자", EnumSet.of(MemberRole.USER));
        Authentication token = new UsernamePasswordAuthenticationToken(principal, null,
            Collections.singletonList(new SimpleGrantedAuthority("ROLE_ADMIN")));
        assertFalse(policy.isMember(token));
        assertFalse(policy.hasRole(token, "ADMIN"));
    }

    @Test public void roleInputIsCopiedAndCannotBeChangedAfterAuthentication() {
        EnumSet<MemberRole> source = EnumSet.of(MemberRole.USER);
        MemberPrincipal principal = new MemberPrincipal("member-1", "이용자", source);
        source.add(MemberRole.ADMIN);
        assertEquals(EnumSet.of(MemberRole.USER), principal.getRoles());
        try { principal.getRoles().add(MemberRole.ADMIN); fail("Roles must be immutable"); }
        catch (UnsupportedOperationException expected) { }
    }

    @Test(expected = IllegalArgumentException.class) public void blankMemberIdIsRejected() {
        new MemberPrincipal(" ", "이용자", EnumSet.of(MemberRole.USER));
    }
}

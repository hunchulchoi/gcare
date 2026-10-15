package kr.gcare.security;

import org.springframework.security.core.AuthenticationException;

/**
 * Authentication boundary between a credential source and the application.
 * Implementations return the canonical member identity used by business services.
 * The local ID/password implementation is the interim source; a platform SSO adapter
 * must produce the same {@link MemberPrincipal} so business services stay unchanged.
 */
public interface MemberAuthenticator {
    /**
     * @throws org.springframework.security.authentication.BadCredentialsException for any unknown ID or wrong password
     * @throws org.springframework.security.authentication.DisabledException for a verified but unusable account
     */
    MemberPrincipal authenticate(String loginId, String password) throws AuthenticationException;
}

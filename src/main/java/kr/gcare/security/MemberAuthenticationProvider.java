package kr.gcare.security;

import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** Adapts {@link MemberAuthenticator} to Spring Security form login. */
public class MemberAuthenticationProvider implements AuthenticationProvider {
    private final Supplier<MemberAuthenticator> authenticator;

    public MemberAuthenticationProvider(Supplier<MemberAuthenticator> authenticator) {
        this.authenticator = authenticator;
    }

    @Override
    public Authentication authenticate(Authentication request) {
        MemberAuthenticator delegate = authenticator.get();
        if (delegate == null) throw new AuthenticationServiceException("Member authentication is not configured");
        Object credentials = request.getCredentials();
        return authenticated(delegate.authenticate(request.getName(), credentials == null ? null : credentials.toString()));
    }

    /** Builds the trusted session token. A future SSO adapter should reuse this mapping. */
    public static Authentication authenticated(MemberPrincipal principal) {
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getRoles().stream()
            .map(role -> new SimpleGrantedAuthority("ROLE_" + role.name())).collect(Collectors.toList()));
    }

    @Override
    public boolean supports(Class<?> type) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(type);
    }
}

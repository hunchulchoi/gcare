package kr.gcare.security;

import java.sql.Timestamp;
import java.util.EnumSet;
import javax.sql.DataSource;
import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import static org.junit.Assert.*;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes = {PersistenceTestConfig.class, SecurityConfig.class, WebConfig.class})
public class LocalAuthenticatorTest {
    private static final String SECRET = "synthetic-pass-" + System.nanoTime();
    @Autowired private MemberAuthenticator authenticator;
    @Autowired private DataSource dataSource;
    private JdbcTemplate jdbc;

    /** Mirrors the documented provisioning SQL template in docs/access-control.md. */
    static void provision(JdbcTemplate jdbc, String loginId, String memberId, String name, String hash, boolean enabled, String... roles) {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        jdbc.update("insert into gcare_local_account (login_id, member_id, display_name, password_hash, enabled, created_at, updated_at) values (?,?,?,?,?,?,?)",
            loginId, memberId, name, hash, enabled, now, now);
        for (String role : roles) jdbc.update("insert into gcare_local_account_role (login_id, member_role) values (?,?)", loginId, role);
    }

    @Before public void setUp() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("delete from gcare_local_account_role");
        jdbc.update("delete from gcare_local_account");
        String hash = LocalPasswordHashTool.hash(SECRET.toCharArray());
        provision(jdbc, "local-user", "member-local-1", "합성 이용자", hash, true, "USER", "CAREGIVER");
        provision(jdbc, "local-off", "member-local-2", "합성 비활성", hash, false, "USER");
        provision(jdbc, "local-norole", "member-local-3", "합성 무역할", hash, true);
    }

    @Test public void validCredentialsProduceMemberPrincipalWithStoredRoles() {
        MemberPrincipal principal = authenticator.authenticate("local-user", SECRET);
        assertEquals("member-local-1", principal.getMemberId());
        assertEquals("합성 이용자", principal.getDisplayName());
        assertEquals(EnumSet.of(MemberRole.USER, MemberRole.CAREGIVER), principal.getRoles());
    }

    @Test public void wrongPasswordUnknownIdAndBlankInputAreGenericBadCredentials() {
        assertThrows(BadCredentialsException.class, () -> authenticator.authenticate("local-user", SECRET + "x"));
        assertThrows(BadCredentialsException.class, () -> authenticator.authenticate("nobody", SECRET));
        assertThrows(BadCredentialsException.class, () -> authenticator.authenticate("", SECRET));
        assertThrows(BadCredentialsException.class, () -> authenticator.authenticate(null, null));
        assertThrows(BadCredentialsException.class, () -> authenticator.authenticate("LOCAL-USER", SECRET));
    }

    @Test public void disabledOrRolelessAccountsAreRejectedOnlyAfterPasswordCheck() {
        assertThrows(DisabledException.class, () -> authenticator.authenticate("local-off", SECRET));
        assertThrows(BadCredentialsException.class, () -> authenticator.authenticate("local-off", "wrong"));
        assertThrows(DisabledException.class, () -> authenticator.authenticate("local-norole", SECRET));
    }

    @Test public void storedCredentialIsBcryptHashNotPlaintext() {
        String stored = jdbc.queryForObject("select password_hash from gcare_local_account where login_id=?", String.class, "local-user");
        assertTrue(stored.startsWith("$2a$"));
        assertFalse(stored.contains(SECRET));
        assertTrue(new BCryptPasswordEncoder().matches(SECRET, stored));
    }

    @Test public void hashToolRejectsEmptyPasswordAndSaltsEachHash() {
        assertThrows(IllegalArgumentException.class, () -> LocalPasswordHashTool.hash(new char[0]));
        assertThrows(IllegalArgumentException.class, () -> LocalPasswordHashTool.hash(null));
        assertNotEquals(LocalPasswordHashTool.hash(SECRET.toCharArray()), LocalPasswordHashTool.hash(SECRET.toCharArray()));
    }

    @Test public void providerBuildsTrustedMemberTokenWithoutCredentials() {
        MemberAuthenticationProvider provider = new MemberAuthenticationProvider(() -> authenticator);
        Authentication result = provider.authenticate(new UsernamePasswordAuthenticationToken("local-user", SECRET));
        assertTrue(result.isAuthenticated());
        assertNull(result.getCredentials());
        assertTrue(result.getPrincipal() instanceof MemberPrincipal);
        AccessPolicy policy = new AccessPolicy();
        assertTrue(policy.hasRole(result, "USER"));
        assertTrue(policy.hasRole(result, "CAREGIVER"));
        assertFalse(policy.hasRole(result, "ADMIN"));
        assertThrows(BadCredentialsException.class,
            () -> provider.authenticate(new UsernamePasswordAuthenticationToken("local-user", "wrong")));
    }

    @Test public void providerFailsClosedWhenNoAuthenticatorIsConfigured() {
        MemberAuthenticationProvider provider = new MemberAuthenticationProvider(() -> null);
        assertThrows(AuthenticationServiceException.class,
            () -> provider.authenticate(new UsernamePasswordAuthenticationToken("local-user", SECRET)));
    }
}

package kr.gcare.service;

import java.util.UUID;
import kr.gcare.persistence.account.LocalAccount;
import kr.gcare.persistence.account.LocalAccountRepository;
import kr.gcare.security.MemberAuthenticator;
import kr.gcare.security.MemberPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Local ID/password authentication against {@link LocalAccount}. */
@Service
public class LocalMemberAuthenticator implements MemberAuthenticator {
    private static final String FAILURE = "Invalid login ID or password";
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    // Compared for unknown IDs so that response time does not reveal whether an account exists.
    private final String unknownAccountHash = encoder.encode(UUID.randomUUID().toString());
    private final LocalAccountRepository accounts;

    @Autowired public LocalMemberAuthenticator(LocalAccountRepository accounts) { this.accounts = accounts; }

    @Override
    @Transactional(readOnly = true)
    public MemberPrincipal authenticate(String loginId, String password) {
        if (loginId == null || loginId.isEmpty() || loginId.length() > 64 || password == null || password.isEmpty()) {
            throw new BadCredentialsException(FAILURE);
        }
        LocalAccount account = accounts.find(loginId);
        boolean matches = encoder.matches(password, account == null ? unknownAccountHash : account.getPasswordHash());
        if (account == null || !matches) throw new BadCredentialsException(FAILURE);
        if (!account.isEnabled() || account.getRoles().isEmpty()) throw new DisabledException(FAILURE);
        return new MemberPrincipal(account.getMemberId(), account.getDisplayName(), account.getRoles());
    }
}

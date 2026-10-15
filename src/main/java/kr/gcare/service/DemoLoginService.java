package kr.gcare.service;

import java.util.EnumMap;
import java.util.Map;
import kr.gcare.persistence.account.LocalAccount;
import kr.gcare.persistence.account.LocalAccountRepository;
import kr.gcare.security.MemberPrincipal;
import kr.gcare.security.MemberRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Demo build only: one-click login per role. {@code gcare.demo.login-accounts} maps roles to local login IDs
 * (for example {@code ADMIN=demo-admin,USER=demo-user}). Unset or empty means the feature is off.
 * It must stay unset in production because it signs in without a password.
 */
@Service
public class DemoLoginService {
    static final String PROPERTY = "gcare.demo.login-accounts";
    private final Environment environment;
    private final LocalAccountRepository accounts;

    @Autowired public DemoLoginService(Environment environment, LocalAccountRepository accounts) {
        this.environment = environment;
        this.accounts = accounts;
    }

    /** Configured role → login ID, in role order. Malformed entries and unknown roles are ignored. */
    public Map<MemberRole, String> configuredAccounts() {
        Map<MemberRole, String> result = new EnumMap<>(MemberRole.class);
        String value = environment.getProperty(PROPERTY, "");
        for (String entry : value.split(",")) {
            String[] pair = entry.split("=", 2);
            if (pair.length != 2 || pair[1].trim().isEmpty()) continue;
            try { result.put(MemberRole.valueOf(pair[0].trim()), pair[1].trim()); } catch (IllegalArgumentException ignored) { }
        }
        return result;
    }

    /** The principal for the role's demo account, or null when not configured, disabled or lacking the role. */
    @Transactional(readOnly = true)
    public MemberPrincipal login(String role) {
        MemberRole memberRole;
        try { memberRole = MemberRole.valueOf(role == null ? "" : role); } catch (IllegalArgumentException e) { return null; }
        String loginId = configuredAccounts().get(memberRole);
        LocalAccount account = loginId == null ? null : accounts.find(loginId);
        if (account == null || !account.isEnabled() || !account.getRoles().contains(memberRole)) return null;
        return new MemberPrincipal(account.getMemberId(), account.getDisplayName(), account.getRoles());
    }
}

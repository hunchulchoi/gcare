package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.account.LocalAccount;
import kr.gcare.persistence.account.LocalAccountRepository;
import kr.gcare.security.MemberDirectory;
import kr.gcare.security.MemberRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Interim {@link MemberDirectory} backed by {@link LocalAccount}. Replaced by the SSO adapter's directory later. */
@Service @Transactional(readOnly = true)
public class LocalMemberDirectory implements MemberDirectory {
    private final LocalAccountRepository accounts;

    @Autowired public LocalMemberDirectory(LocalAccountRepository accounts) { this.accounts = accounts; }

    @Override public Entry find(String memberId) {
        return memberId == null ? null : findAll(Collections.singleton(memberId)).get(memberId);
    }

    @Override public Map<String, Entry> findAll(Collection<String> memberIds) {
        Map<String, Entry> result = new HashMap<>();
        for (LocalAccount account : accounts.findByMemberIds(memberIds)) result.put(account.getMemberId(), entry(account));
        return result;
    }

    @Override public List<Entry> search(MemberRole role, String query) {
        List<Entry> result = new ArrayList<>();
        for (LocalAccount account : accounts.search(role, query == null ? "" : query)) result.add(entry(account));
        return result;
    }

    private static Entry entry(LocalAccount a) { return new Entry(a.getMemberId(), a.getDisplayName(), a.getRoles(), a.isEnabled()); }
}

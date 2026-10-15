package kr.gcare.persistence.account;

import java.util.Collections;
import java.util.Date;
import java.util.EnumSet;
import java.util.Set;
import javax.persistence.*;
import kr.gcare.security.MemberRole;

/** Interim local ID/password account. To be replaced by the platform SSO adapter when its specification is available. */
@Entity
@Table(name = "gcare_local_account", uniqueConstraints = @UniqueConstraint(name = "uk_local_account_member", columnNames = "member_id"))
public class LocalAccount {
    @Id @Column(name = "login_id", length = 64, updatable = false) private String loginId;
    @Column(name = "member_id", nullable = false, length = 255, updatable = false) private String memberId;
    @Column(name = "display_name", nullable = false, length = 128) private String displayName;
    @Column(name = "password_hash", nullable = false, length = 72) private String passwordHash;
    @Column(nullable = false) private boolean enabled;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "gcare_local_account_role", joinColumns = @JoinColumn(name = "login_id"))
    @Enumerated(EnumType.STRING) @Column(name = "member_role", nullable = false, length = 16)
    private Set<MemberRole> roles;
    @Temporal(TemporalType.TIMESTAMP) @Column(name = "created_at", nullable = false, updatable = false) private Date createdAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name = "updated_at", nullable = false) private Date updatedAt;

    protected LocalAccount() { }

    public String getLoginId() { return loginId; }
    public String getMemberId() { return memberId; }
    public String getDisplayName() { return displayName; }
    public String getPasswordHash() { return passwordHash; }
    public boolean isEnabled() { return enabled; }
    public Set<MemberRole> getRoles() {
        EnumSet<MemberRole> copy = EnumSet.noneOf(MemberRole.class);
        if (roles != null) copy.addAll(roles);
        return Collections.unmodifiableSet(copy);
    }
}

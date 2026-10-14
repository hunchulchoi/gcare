package kr.gcare.support;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.stream.Collectors;
import kr.gcare.security.MemberPrincipal;
import kr.gcare.security.MemberRole;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public final class TestMembers {
    private TestMembers() { }
    public static Authentication member(String id, String name, MemberRole... roles) {
        EnumSet<MemberRole> roleSet = EnumSet.noneOf(MemberRole.class);
        roleSet.addAll(Arrays.asList(roles));
        return new UsernamePasswordAuthenticationToken(new MemberPrincipal(id, name, roleSet), null,
            roleSet.stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role.name())).collect(Collectors.toList()));
    }
}

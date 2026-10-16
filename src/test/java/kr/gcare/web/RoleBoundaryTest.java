package kr.gcare.web;

import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.security.MemberRole;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@RunWith(SpringJUnit4ClassRunner.class)
@WebAppConfiguration
@ContextConfiguration(classes = {WebConfig.class, SecurityConfig.class})
public class RoleBoundaryTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;
    @Before public void setUp() { mvc = webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test public void eachRoleSeesItsCompleteMenuWithoutOtherRoleEntries() throws Exception {
        mvc.perform(get("/user").with(authentication(member("u1", "이용자", MemberRole.USER))))
            .andExpect(status().isOk()).andExpect(content().string(containsString("아이정보 관리"))).andExpect(content().string(containsString("돌봄 수요 관리")))
            .andExpect(content().string(containsString("만족도·후기")))
            .andExpect(content().string(not(containsString("돌보미 심사"))));
        mvc.perform(get("/caregiver").with(authentication(member("c1", "돌보미", MemberRole.CAREGIVER))))
            .andExpect(status().isOk()).andExpect(content().string(containsString("프로필·심사")))
            .andExpect(content().string(containsString("활동 실적")));
        mvc.perform(get("/admin").with(authentication(member("a1", "관리자", MemberRole.ADMIN))))
            .andExpect(status().isOk()).andExpect(content().string(containsString("돌보미 심사")))
            .andExpect(content().string(containsString("알림 발송 이력")));
    }

    @Test public void userCannotAccessAdminPageApiOrFile() throws Exception {
        for (String path : new String[] {"/admin", "/api/admin/members", "/files/admin/evidence"}) {
            mvc.perform(get(path).with(authentication(member("u1", "이용자", MemberRole.USER))))
                .andExpect(status().isForbidden());
        }
    }

    @Test public void roleCannotBeForgedInRequestHeadersOrParameters() throws Exception {
        mvc.perform(get("/admin").param("role", "ADMIN").header("X-Role", "ADMIN")
            .with(authentication(member("u1", "이용자", MemberRole.USER))))
            .andExpect(status().isForbidden());
    }

    @Test public void unmappedPrincipalIsDeniedEvenWithAdminAuthority() throws Exception {
        mvc.perform(get("/admin").with(user("member").roles("ADMIN")))
            .andExpect(status().isForbidden());
    }

    @Test public void caregiverCannotAccessUserPageOrApi() throws Exception {
        for (String path : new String[] {"/user", "/api/user/children", "/files/user/accounts"}) {
            mvc.perform(get(path).with(authentication(member("c1", "돌보미", MemberRole.CAREGIVER))))
                .andExpect(status().isForbidden());
        }
    }

    @Test public void forbiddenHtmxAndApiRequestsReturnSafeErrorCodes() throws Exception {
        mvc.perform(get("/admin").header("HX-Request", "true")
            .with(authentication(member("u1", "이용자", MemberRole.USER))))
            .andExpect(status().isForbidden()).andExpect(header().doesNotExist("HX-Redirect"));
        mvc.perform(get("/api/admin/members").with(authentication(member("u1", "이용자", MemberRole.USER))))
            .andExpect(status().isForbidden()).andExpect(content().contentTypeCompatibleWith("application/json"))
            .andExpect(content().string(containsString("ACCESS_DENIED")));
    }

    @Test public void amountRulesApiRequiresTypedAdminForListDetailPostAndDelete() throws Exception {
        String list="/api/admin/voucher-categories/amt-bound/amount-rules";
        String detail=list+"/00000000-0000-4000-8000-000000000001";
        String body="{\"amount\":1000}";
        for(String path:new String[]{list,detail}){
            mvc.perform(get(path)).andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
            mvc.perform(get(path).with(authentication(member("u1","이용자",MemberRole.USER))))
                .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
            mvc.perform(get(path).with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
        }
        mvc.perform(post(list).with(csrf()).contentType("application/json").content(body))
            .andExpect(status().isUnauthorized()).andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(post(list).with(authentication(member("u1","이용자",MemberRole.USER))).with(csrf())
                .contentType("application/json").content(body))
            .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
        mvc.perform(post(list).with(user("forged").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(delete(detail).with(csrf())).andExpect(status().isUnauthorized())
            .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(delete(detail).with(authentication(member("u1","이용자",MemberRole.USER))).with(csrf()))
            .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
        mvc.perform(delete(detail).with(user("forged").roles("ADMIN")).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(get(list).with(authentication(member("a1","관리자",MemberRole.ADMIN))))
            .andExpect(status().isNotFound());
        mvc.perform(get(detail).with(authentication(member("a1","관리자",MemberRole.ADMIN))))
            .andExpect(status().isNotFound());
        mvc.perform(post(list).with(authentication(member("a1","관리자",MemberRole.ADMIN))).with(csrf())
                .contentType("application/json").content(body)).andExpect(status().isNotFound());
        mvc.perform(delete(detail).with(authentication(member("a1","관리자",MemberRole.ADMIN))).with(csrf()))
            .andExpect(status().isNotFound());
    }

    @Test public void careDemandSnapshotApiRequiresAuthAndRejectsForgedAndNonUserRoles() throws Exception {
        String list="/api/care-demands/00000000-0000-4000-8000-000000000031/snapshots";
        String detail=list+"/00000000-0000-4000-8000-000000000032";
        for(String path:new String[]{list,detail}){
            mvc.perform(get(path)).andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
            mvc.perform(get(path).with(user("forged").roles("USER"))).andExpect(status().isForbidden())
                .andExpect(content().string(containsString("ACCESS_DENIED")));
            mvc.perform(get(path).with(user("forged").roles("ADMIN"))).andExpect(status().isForbidden());
            mvc.perform(get(path).with(authentication(member("c1","돌보미",MemberRole.CAREGIVER))))
                .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
            mvc.perform(get(path).with(authentication(member("a1","관리자",MemberRole.ADMIN))))
                .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
        }
        mvc.perform(get("/user/care-demands/00000000-0000-4000-8000-000000000031/snapshots")
                .with(authentication(member("c1","돌보미",MemberRole.CAREGIVER))))
            .andExpect(status().isForbidden());
        mvc.perform(get(list).with(authentication(member("u1","이용자",MemberRole.USER))))
            .andExpect(status().isNotFound());
        mvc.perform(get(detail).with(authentication(member("u1","이용자",MemberRole.USER))))
            .andExpect(status().isNotFound());
    }
    @Test public void childApiRejectsNonUserRolesBeforePersistenceRouting() throws Exception {
        String list="/api/children",detail=list+"/00000000-0000-4000-8000-000000000041";
        for(MemberRole role:new MemberRole[]{MemberRole.CAREGIVER,MemberRole.ADMIN}) {
            org.springframework.security.core.Authentication actor=member("non-user","Synthetic",role);
            for(String path:new String[]{list,list+"/form-policy",detail})
                mvc.perform(get(path).with(authentication(actor))).andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith("application/json"))
                    .andExpect(content().string(containsString("ACCESS_DENIED")));
            mvc.perform(post(list).with(authentication(actor)).with(csrf()).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
            mvc.perform(put(detail).with(authentication(actor)).with(csrf()).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
            mvc.perform(delete(detail).with(authentication(actor)).with(csrf())).andExpect(status().isForbidden())
                .andExpect(content().string(containsString("ACCESS_DENIED")));
        }
    }
    @Test public void childApiRequiresTypedUserAndDoesNotTrustRoleParameters() throws Exception {
        String list="/api/children",detail=list+"/00000000-0000-4000-8000-000000000042";
        mvc.perform(get(list).with(user("forged").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get(list).with(authentication(member("c","Synthetic",MemberRole.CAREGIVER)))
            .param("role","USER").header("X-Role","USER")).andExpect(status().isForbidden())
            .andExpect(content().string(containsString("ACCESS_DENIED")));
        for(String path:new String[]{list,list+"/form-policy",detail})
            mvc.perform(get(path).with(authentication(member("u","Synthetic",MemberRole.USER)))).andExpect(status().isNotFound());
        mvc.perform(post(list).with(authentication(member("u","Synthetic",MemberRole.USER))).with(csrf())
            .contentType("application/json").content("{}")).andExpect(status().isNotFound());
        mvc.perform(put(detail).with(authentication(member("u","Synthetic",MemberRole.USER))).with(csrf())
            .contentType("application/json").content("{}")).andExpect(status().isNotFound());
        mvc.perform(delete(detail).with(authentication(member("u","Synthetic",MemberRole.USER))).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get(list).with(authentication(member("both","Synthetic",MemberRole.USER,MemberRole.CAREGIVER))))
            .andExpect(status().isNotFound());
    }

    @Test public void careDemandListPageRejectsCaregiverAndAdmin() throws Exception {
        for(MemberRole role:new MemberRole[]{MemberRole.CAREGIVER,MemberRole.ADMIN})
            mvc.perform(get("/user/care-demands").with(authentication(member("non-user-page","Synthetic",role))))
                .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Location"))
                .andExpect(content().string(not(containsString("data-demand-manager"))));
    }

    @Test public void matchRequestApiRejectsNonUserRolesBeforePersistenceRouting() throws Exception {
        String list="/api/match-requests",detail=list+"/00000000-0000-4000-8000-000000000052";
        for(MemberRole role:new MemberRole[]{MemberRole.CAREGIVER,MemberRole.ADMIN}) {
            org.springframework.security.core.Authentication actor=member("non-user-match","Synthetic",role);
            for(String path:new String[]{list,detail})
                mvc.perform(get(path).with(authentication(actor))).andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith("application/json"))
                    .andExpect(content().string(containsString("ACCESS_DENIED")));
            mvc.perform(post(list).with(authentication(actor)).with(csrf()).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
        }
        mvc.perform(get(list)).andExpect(status().isUnauthorized())
            .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
    }

}

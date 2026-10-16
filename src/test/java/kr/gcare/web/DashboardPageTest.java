package kr.gcare.web;

import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.security.MemberRole;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import static kr.gcare.support.TestMembers.member;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/** The role service homes show a 현황 section of linked status cards when persistence is available. */
@RunWith(SpringJUnit4ClassRunner.class)
@WebAppConfiguration
@ActiveProfiles("persistence")
@ContextConfiguration(classes = {PersistenceTestConfig.class, SecurityConfig.class, WebConfig.class})
public class DashboardPageTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;

    @Before public void setUp() { mvc = webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test public void userHomeListsStatusCardsLinkedToTheActingPages() throws Exception {
        mvc.perform(get("/user").with(authentication(member("dash-page-user", "김보호", MemberRole.USER))))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("id=\"dashboard-status-title\"")))
            .andExpect(content().string(containsString("class=\"status-cards\"")))
            .andExpect(content().string(containsString("등록한 자녀")))
            .andExpect(content().string(containsString("href=\"/user/children\"")))
            .andExpect(content().string(containsString("href=\"/user/satisfaction-reviews\"")))
            .andExpect(content().string(containsString("href=\"/user/voucher-claims\"")))
            .andExpect(content().string(containsString("처리 중인 청구가 없습니다.")))
            .andExpect(content().string(not(containsString("심사 대기 제출본"))));
    }

    @Test public void bandPointsAtTheNextStepAndEmptyStatusCardsStayCompact() throws Exception {
        String user = mvc.perform(get("/user").with(authentication(member("dash-next-user", "김보호", MemberRole.USER))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(user.contains("class=\"krds-btn medium primary dashboard-next\""));
        assertTrue(user.contains("href=\"/user/children\""));
        assertTrue(user.contains("다음 할 일: 아이정보 등록"));
        assertTrue(user.contains("class=\"is-empty\""));
        mvc.perform(get("/caregiver").with(authentication(member("dash-next-cg", "돌보미", MemberRole.CAREGIVER))))
            .andExpect(content().string(containsString("다음 할 일: 프로필 심사 상태 확인")))
            .andExpect(content().string(containsString("href=\"/caregiver/profile\" class=\"krds-btn medium primary dashboard-next\"")));
    }

    @Test public void caregiverAndAdminHomesShowTheirOwnCards() throws Exception {
        mvc.perform(get("/caregiver").with(authentication(member("dash-page-cg", "돌보미", MemberRole.CAREGIVER))))
            .andExpect(status().isOk()).andExpect(content().string(containsString("프로필 심사 상태")))
            .andExpect(content().string(containsString("href=\"/caregiver/match-requests\"")));
        mvc.perform(get("/admin").with(authentication(member("dash-page-admin", "관리자", MemberRole.ADMIN))))
            .andExpect(status().isOk()).andExpect(content().string(containsString("심사 대기 제출본")))
            .andExpect(content().string(containsString("href=\"/admin/profile-submissions\"")))
            .andExpect(content().string(containsString("href=\"/admin/notification-dispatches\"")));
    }

    @Test public void dashboardHasRoleBadgeGreetingSummaryAndIconTiles() throws Exception {
        String user = mvc.perform(get("/user").with(authentication(member("dash-band-user", "김보호", MemberRole.USER))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(user.contains("class=\"dashboard-band\""));
        assertTrue(user.contains("<span class=\"dashboard-role\">이용자</span>"));
        assertTrue(user.contains("지금 처리할 일이 없습니다."));
        assertTrue(user.contains("class=\"quick-tiles quick-tiles-detail\""));
        assertTrue(user.contains("<a href=\"/user/caregivers\" class=\"quick-tile\">"));
        assertTrue(user.contains("class=\"quick-icon\""));
        assertTrue(user.contains("class=\"status-icon\""));
        assertTrue(user.contains("class=\"dashboard-steps\""));
        mvc.perform(get("/caregiver").with(authentication(member("dash-band-cg", "돌보미", MemberRole.CAREGIVER))))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("<span class=\"dashboard-role\">돌보미</span>")))
            .andExpect(content().string(containsString("지금 처리할 일: 프로필 심사 상태 작성 전")))
            .andExpect(content().string(not(containsString("지금 처리할 일이 없습니다."))));
        mvc.perform(get("/admin").with(authentication(member("dash-band-admin", "관리자", MemberRole.ADMIN))))
            .andExpect(content().string(containsString("<span class=\"dashboard-role\">관리자</span>")));
    }
}

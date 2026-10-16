package kr.gcare.web;

import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static kr.gcare.support.TestMembers.member;
import kr.gcare.security.MemberRole;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

@RunWith(SpringJUnit4ClassRunner.class)
@WebAppConfiguration
@ContextConfiguration(classes = {WebConfig.class, SecurityConfig.class})
public class WebBoundaryTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;

    private static org.hamcrest.Matcher<String> matchesPattern(String regex) {
        return new org.hamcrest.CustomTypeSafeMatcher<String>("matches " + regex) {
            @Override protected boolean matchesSafely(String actual) { return java.util.regex.Pattern.compile(regex).matcher(actual).matches(); }
        };
    }

    @Test public void caregiverProfileWithoutPersistenceHasNoWorkingForm() throws Exception {
        mvc.perform(get("/caregiver/profile").with(authentication(member("caregiver", "Test", MemberRole.CAREGIVER))))
            .andExpect(status().isServiceUnavailable()).andExpect(content().string(not(containsString("data-profile-manager"))));
    }

    @Test public void matchRequestsWithoutPersistenceReturnsUnavailableWithoutWorkingTable() throws Exception {
        mvc.perform(get("/user/match-requests").with(authentication(member("match-page-user","Test",MemberRole.USER))))
            .andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(not(containsString("<section data-match-requests"))));
    }

    @Test public void caregiverSearchWithoutPersistenceReturnsUnavailableWithoutWorkingTable() throws Exception {
        mvc.perform(get("/user/caregivers").with(authentication(member("search-page-user","Test",MemberRole.USER))))
            .andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(not(containsString("<section data-caregiver-search"))));
        mvc.perform(get("/user/caregivers").with(authentication(member("search-page-cg","Test",MemberRole.CAREGIVER)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/caregivers")).andExpect(status().isUnauthorized());
    }

    @Test public void favoriteCaregiversWithoutPersistenceReturnsUnavailableWithoutWorkingTable() throws Exception {
        mvc.perform(get("/user/favorite-caregivers").with(authentication(member("fav-page-user","Test",MemberRole.USER))))
            .andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(not(containsString("<section data-favorite-caregivers"))));
        mvc.perform(get("/user/favorite-caregivers").with(authentication(member("fav-page-cg","Test",MemberRole.CAREGIVER)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/user/favorite-caregivers")).andExpect(status().isUnauthorized());
    }

    @Test public void caregiverDecisionPathsEnforceRoleWithoutPersistence() throws Exception {
        for(String action:new String[]{"approve","decline"}) {
            String path="/api/caregiver/match-requests/00000000-0000-4000-8000-000000000001/"+action;
            mvc.perform(post(path).with(csrf())).andExpect(status().isUnauthorized());
            for(MemberRole role:new MemberRole[]{MemberRole.USER,MemberRole.ADMIN})
                mvc.perform(post(path).with(authentication(member("caregiver-a","Test",role))).with(csrf())).andExpect(status().isForbidden());
            mvc.perform(post(path).with(user("forged").roles("CAREGIVER")).with(csrf())).andExpect(status().isForbidden());
            mvc.perform(post(path).with(authentication(member("caregiver-a","Test",MemberRole.CAREGIVER))).with(csrf())).andExpect(status().isNotFound());
        }
    }

    @Test public void caregiverMatchPageWithoutPersistenceHasNoWorkingTable()throws Exception {
        mvc.perform(get("/caregiver/match-requests").with(authentication(member("caregiver-a","Test",MemberRole.CAREGIVER))))
            .andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(not(containsString("<section data-caregiver-match-requests"))));
    }

    @Before public void setUp() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test public void referrerPolicyProtectsPagesAssetsAndSecurityFailureResponses() throws Exception {
        mvc.perform(get("/"))
            .andExpect(status().isOk()).andExpect(header().string("Referrer-Policy", "no-referrer"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("X-Frame-Options", "DENY"));
        mvc.perform(get("/assets/app.js"))
            .andExpect(status().isOk()).andExpect(header().string("Referrer-Policy", "no-referrer"));
        mvc.perform(get("/account").with(authentication(member("u1", "Test", MemberRole.USER))))
            .andExpect(status().isOk()).andExpect(header().string("Referrer-Policy", "no-referrer"));
        mvc.perform(get("/account"))
            .andExpect(status().isFound()).andExpect(header().string("Referrer-Policy", "no-referrer"));
        mvc.perform(get("/api/private"))
            .andExpect(status().isUnauthorized()).andExpect(header().string("Referrer-Policy", "no-referrer"));
        mvc.perform(get("/admin").with(authentication(member("u1", "Test", MemberRole.USER))))
            .andExpect(status().isForbidden()).andExpect(header().string("Referrer-Policy", "no-referrer"));
        mvc.perform(delete("/api/session").with(authentication(member("u1", "Test", MemberRole.USER))))
            .andExpect(status().isForbidden()).andExpect(header().string("Referrer-Policy", "no-referrer"));
        mvc.perform(get("/login"))
            .andExpect(status().isServiceUnavailable()).andExpect(header().string("Referrer-Policy", "no-referrer"));
    }

    @Test public void homeRendersThymeleafAndKrdsWithoutBootstrap() throws Exception {
        mvc.perform(get("/"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("아이돌봄 매칭 서비스")))
            .andExpect(content().string(containsString("krds")))
            .andExpect(content().string(not(containsString("bootstrap"))))
            .andExpect(content().string(not(containsString("th:text"))));
    }

    @Test public void homePhotoIsPublicDecorativeAndKeepsLoginLink() throws Exception {
        mvc.perform(get("/"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("src=\"/assets/images/home-care-moment.jpg\"")))
            .andExpect(content().string(containsString("alt=\"\"")))
            .andExpect(content().string(containsString("href=\"/login\"")));
        byte[] photo = mvc.perform(get("/assets/images/home-care-moment.jpg"))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith("image/jpeg"))
            .andReturn().getResponse().getContentAsByteArray();
        assertTrue(photo.length > 1000 && (photo[0] & 0xff) == 0xff && (photo[1] & 0xff) == 0xd8
            && (photo[photo.length - 2] & 0xff) == 0xff && (photo[photo.length - 1] & 0xff) == 0xd9);
    }

    @Test public void homeIsAPublicServiceLandingWithGuidesForBothRoles() throws Exception {
        mvc.perform(get("/"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("href=\"#service-guide\"")))
            .andExpect(content().string(containsString("id=\"service-guide\"")))
            .andExpect(content().string(containsString("이용자(보호자) 이용 절차")))
            .andExpect(content().string(containsString("돌보미 활동 절차")))
            .andExpect(content().string(containsString("최종 확정된 돌보미에게만")))
            .andExpect(content().string(containsString("데모 계정으로 둘러보기")));
    }

    @Test public void homeHasLoginPanelNoticeStripAndSixQuickServicesWithDecorativeIcons() throws Exception {
        String html = mvc.perform(get("/")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String panel = html.substring(html.indexOf("class=\"home-login\""), html.indexOf("id=\"home-features-title\""));
        assertTrue(panel.contains("로그인하시면 필요한 서비스를 바로 확인할 수 있습니다."));
        assertTrue(panel.contains("href=\"/login\" class=\"krds-btn large primary\""));
        assertTrue(panel.contains("시연용 데모 계정으로 역할별 화면을 체험할 수 있습니다."));
        assertTrue(panel.contains("class=\"home-notice\""));
        assertTrue(panel.contains("시연용 데모 누리집입니다. 화면의 데이터는 모두 가상의 자료입니다."));
        assertTrue(panel.contains("자주 찾는 서비스"));
        String hero = html.substring(html.indexOf("<section class=\"home-hero\""), html.indexOf("class=\"home-notice\""));
        assertEquals("hero must close before the notice strip", hero.split("<section", -1).length - 1, hero.split("</section>", -1).length - 1);
        String quick = panel.substring(panel.indexOf("class=\"quick-tiles\""));
        for (String label : new String[] {"돌보미 찾기", "돌봄 수요 등록", "신청 내역", "만족도·후기", "돌보미 활동 등록", "이용 안내"}) {
            assertTrue(label, quick.contains(label));
        }
        assertEquals(6, quick.split("class=\"quick-icon\"", -1).length - 1);
        assertEquals(6, quick.split("<svg aria-hidden=\"true\" focusable=\"false\"", -1).length - 1);
        assertTrue(quick.contains("href=\"#service-guide\""));
        assertFalse(html.contains("demo-login"));
    }

    @Test public void serviceGuideIsAnInfographicFlowWithDecorativeIconsAndTextSteps() throws Exception {
        String html = mvc.perform(get("/")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String guide = html.substring(html.indexOf("id=\"service-guide\""), html.indexOf("id=\"home-trust-title\""));
        assertTrue(guide.contains("class=\"flow\""));
        assertEquals(10, guide.split("class=\"flow-icon\"", -1).length - 1);
        assertEquals(10, guide.split("<svg aria-hidden=\"true\"", -1).length - 1);
        assertTrue(guide.contains("flow-meet"));
    }

    @Test public void everyPublicPageCarriesTheDemoMastheadAndFooterNotice() throws Exception {
        for (String path : new String[] {"/", "/login"}) {
            mvc.perform(get(path))
                .andExpect(content().string(containsString("id=\"krds-masthead\"")))
                .andExpect(content().string(containsString("시연용 데모 누리집")))
                .andExpect(content().string(containsString("운영기관 정보는 확정 후 표시합니다")));
        }
    }

    @Test public void headerShowsTheKrdsMainMenuForTheSignedInRoleAndPublicLinksOtherwise() throws Exception {
        mvc.perform(get("/"))
            .andExpect(content().string(containsString("class=\"krds-main-menu\"")))
            .andExpect(content().string(containsString("href=\"/#service-guide\"")));
        mvc.perform(get("/account").with(authentication(member("menu-user", "Test", MemberRole.USER))))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("class=\"gnb-main-trigger\"")))
            .andExpect(content().string(containsString("href=\"/user/match-requests\"")))
            .andExpect(content().string(not(containsString("href=\"/admin/statistics\""))));
    }

    @Test public void anonymousHeaderShowsLogoLoginAndAllMenuWithoutAccountLinks() throws Exception {
        mvc.perform(get("/"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("class=\"site-logo\"")))
            .andExpect(content().string(containsString("아이돌봄 매칭 서비스</span>")))
            .andExpect(content().string(containsString("ico-login")))
            .andExpect(content().string(containsString("ico-all")))
            .andExpect(content().string(containsString("href=\"/login\"")))
            .andExpect(content().string(not(containsString("ico-my"))))
            .andExpect(content().string(not(containsString("action=\"/logout\""))))
            .andExpect(content().string(not(containsString("공식 전자정부"))));
    }

    @Test public void signedInHeaderShowsNameAccountAndPostLogoutWithCsrf() throws Exception {
        mvc.perform(get("/account").with(authentication(member("util-user", "김보호", MemberRole.USER))))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("class=\"header-member\"")))
            .andExpect(content().string(containsString("ico-my")))
            .andExpect(content().string(containsString("ico-all")))
            .andExpect(content().string(containsString("class=\"header-logout\"")))
            .andExpect(content().string(containsString("ico-logout")))
            .andExpect(content().string(not(containsString("ico-login\""))))
            .andExpect(content().string(matchesPattern("(?s).*<form[^>]*class=\"header-logout\"[^>]*method=\"post\"[^>]*action=\"/logout\".*name=\"_csrf\".*")));
    }

    @Test public void accountPageOffersLogoutOnlyOnceThroughTheHeader() throws Exception {
        String html = mvc.perform(get("/account").with(authentication(member("one-logout", "김보호", MemberRole.USER))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(1, html.split("action=\"/logout\"", -1).length - 1);
    }

    @Test public void footerFollowsKrdsStructureWithOwnCopyrightAndNoGovernmentIdentifier() throws Exception {
        mvc.perform(get("/"))
            .andExpect(content().string(containsString("id=\"krds-footer\"")))
            .andExpect(content().string(containsString("© 2026 아이돌봄 매칭 서비스 (시연용)")))
            .andExpect(content().string(containsString("class=\"point\"")))
            .andExpect(content().string(containsString("운영기관 정보는 확정 후 표시합니다")))
            .andExpect(content().string(not(containsString("KRDS - Korea"))))
            .andExpect(content().string(not(containsString("krds-identifier"))));
    }

    @Test public void subPageBreadcrumbShowsServiceHomeGroupAndCurrentPage() throws Exception {
        mvc.perform(get("/user/match-requests").with(authentication(member("bc-user", "Test", MemberRole.USER))))
            .andExpect(status().isServiceUnavailable())
            .andExpect(content().string(containsString("class=\"krds-breadcrumb-wrap\"")))
            .andExpect(content().string(containsString("href=\"/user\"")))
            .andExpect(content().string(containsString("이용자 서비스")))
            .andExpect(content().string(matchesPattern("(?s).*<ol class=\"breadcrumb\">.*홈.*이용자 서비스.*돌봄 신청.*aria-current=\"page\"[^>]*>신청 내역.*")));
        mvc.perform(get("/sitemap").with(authentication(member("bc-user2", "Test", MemberRole.USER))))
            .andExpect(content().string(matchesPattern("(?s).*<ol class=\"breadcrumb\">.*홈.*aria-current=\"page\"[^>]*>서비스 전체 메뉴.*")));
        mvc.perform(get("/user").with(authentication(member("bc-user3", "Test", MemberRole.USER))))
            .andExpect(content().string(not(containsString("krds-breadcrumb-wrap"))));
        mvc.perform(get("/login"))
            .andExpect(content().string(not(containsString("krds-breadcrumb-wrap"))));
    }

    @Test public void startSendsEachRoleToItsServiceHomeAndMultiRoleMembersToAccount() throws Exception {
        mvc.perform(get("/start").with(authentication(member("s-user", "Test", MemberRole.USER)))).andExpect(redirectedUrl("/user"));
        mvc.perform(get("/start").with(authentication(member("s-cg", "Test", MemberRole.CAREGIVER)))).andExpect(redirectedUrl("/caregiver"));
        mvc.perform(get("/start").with(authentication(member("s-admin", "Test", MemberRole.ADMIN)))).andExpect(redirectedUrl("/admin"));
        mvc.perform(get("/start").with(authentication(member("s-multi", "Test", MemberRole.USER, MemberRole.CAREGIVER)))).andExpect(redirectedUrl("/account"));
        mvc.perform(get("/start")).andExpect(redirectedUrl("/login"));
    }

    @Test public void userServiceHomeIsADashboardWithGreetingStepsAndDescribedMenuGroups() throws Exception {
        mvc.perform(get("/user").with(authentication(member("dash-user", "김보호", MemberRole.USER))))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("김보호님")))
            .andExpect(content().string(containsString("class=\"dashboard-steps\"")))
            .andExpect(content().string(containsString("돌봄 신청")))
            .andExpect(content().string(containsString("이용 후 관리")))
            .andExpect(content().string(containsString("조건에 맞는 돌보미를 찾아")))
            .andExpect(content().string(not(containsString("dashboard-status-title"))));
    }

    @Test public void protectedPageRequiresLogin() throws Exception {
        mvc.perform(get("/account")).andExpect(status().isFound())
            .andExpect(redirectedUrl("/login"));
    }

    @Test public void htmxCannotInsertLoginMarkupIntoProtectedFragment() throws Exception {
        mvc.perform(get("/account").header("HX-Request", "true"))
            .andExpect(status().isUnauthorized())
            .andExpect(header().string("HX-Redirect", "/login"));
    }

    @Test public void apiDoesNotRedirectOrLeakSessionDetails() throws Exception {
        mvc.perform(get("/api/private"))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentTypeCompatibleWith("application/json"))
            .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
    }

    @Test public void authenticatedAccountEscapesMemberName() throws Exception {
        mvc.perform(get("/account").with(authentication(member("member-1", "<script>evil</script>", MemberRole.USER))))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("&lt;script&gt;evil&lt;/script&gt;")))
            .andExpect(content().string(not(containsString("<script>evil</script>"))));
    }

    @Test public void logoutRequiresCsrfAndClearsSession() throws Exception {
        mvc.perform(post("/logout").with(user("member")))
            .andExpect(status().isForbidden());
        mvc.perform(post("/logout").with(user("member")).with(csrf()))
            .andExpect(status().isFound()).andExpect(redirectedUrl("/"));
    }

    @Test public void restSessionDeletionRequiresCsrfAndReturnsNoContent() throws Exception {
        mvc.perform(delete("/api/session").with(authentication(member("u1", "이용자", MemberRole.USER))))
            .andExpect(status().isForbidden());
        mvc.perform(delete("/api/session").with(authentication(member("u1", "이용자", MemberRole.USER))).with(csrf()))
            .andExpect(status().isNoContent());
    }

    @Test public void restSessionDeletionAllowsAnonymousLogoutWithCsrfAsNoContent() throws Exception {
        // logoutRequestMatcher: anonymous DELETE+CSRF is idempotent 204 (not 401).
        mvc.perform(delete("/api/session").with(csrf())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/session")).andExpect(status().isForbidden());
    }

    @Test public void restLogoutInvalidatesAuthenticatedSessionAndPreservesContextPath() throws Exception {
        MockHttpSession session = new MockHttpSession();
        SecurityContextImpl securityContext = new SecurityContextImpl();
        securityContext.setAuthentication(member("u1", "이용자", MemberRole.USER));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
            securityContext);
        mvc.perform(delete("/gcare/api/session").contextPath("/gcare").servletPath("/api/session")
            .session(session).with(csrf()).header("HX-Request", "true"))
            .andExpect(status().isNoContent()).andExpect(header().string("HX-Redirect", "/gcare/"));
        assertTrue("Authenticated session must be invalidated", session.isInvalid());
    }

    @Test public void loginWithoutAuthenticatorFailsClosedWithoutForm() throws Exception {
        mvc.perform(get("/login")).andExpect(status().isServiceUnavailable())
            .andExpect(content().string(containsString("로그인을 사용할 수 없습니다")))
            .andExpect(content().string(not(containsString("name=\"password\""))));
        mvc.perform(post("/login").param("loginId", "member").param("password", "synthetic").with(csrf()))
            .andExpect(status().isFound()).andExpect(redirectedUrl("/login?error"))
            .andExpect(org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated());
    }

    @Test public void childPageWithoutPersistenceShowsUnavailableInsteadOfWorkingForm() throws Exception {
        mvc.perform(get("/user/children").with(authentication(member("u1", "Test", MemberRole.USER))))
            .andExpect(status().isServiceUnavailable())
            .andExpect(content().string(not(containsString("data-child-manager"))));
    }
    @Test public void demandPageWithoutPersistenceShowsUnavailable() throws Exception {
        mvc.perform(get("/user/care-demands").with(authentication(member("u1","Test",MemberRole.USER))))
            .andExpect(status().isServiceUnavailable()).andExpect(content().string(not(containsString("data-demand-manager"))));
    }
    @Test public void sitemapRequiresMemberAndHtmxRedirectsSafely() throws Exception {
        mvc.perform(get("/sitemap")).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/sitemap").header("HX-Request","true")).andExpect(status().isUnauthorized()).andExpect(header().string("HX-Redirect","/login"));
        mvc.perform(get("/sitemap").with(user("forged"))).andExpect(status().isForbidden());
    }
    @Test public void userSitemapShowsImplementedRoutesAndKeepsOtherRolesHidden() throws Exception {
        mvc.perform(get("/gcare/sitemap").contextPath("/gcare").servletPath("/sitemap").with(authentication(member("u","Test",MemberRole.USER))))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(containsString("href=\"/gcare/user/children\"")))
            .andExpect(content().string(containsString("href=\"/gcare/user/care-demands\"")))
            .andExpect(content().string(containsString("href=\"/gcare/account/consents\"")))
            .andExpect(content().string(containsString("돌보미 찾기")))
            .andExpect(content().string(containsString("href=\"/gcare/user/caregivers\"")))
            .andExpect(content().string(containsString("href=\"/gcare/user/favorite-caregivers\"")))
            .andExpect(content().string(not(containsString("href=\"/gcare/admin"))))
            .andExpect(content().string(not(containsString("href=\"/gcare/caregiver"))));
    }
    @Test public void caregiverSitemapIncludesCredentialsAndOnlyCaregiverServices() throws Exception {
        mvc.perform(get("/sitemap").with(authentication(member("c","Test",MemberRole.CAREGIVER))))
            .andExpect(status().isOk()).andExpect(content().string(containsString("href=\"/caregiver/credentials\"")))
            .andExpect(content().string(containsString("href=\"/caregiver/calendar\"")))
            .andExpect(content().string(not(containsString("href=\"/user/children\""))))
            .andExpect(content().string(not(containsString("href=\"/admin/profile-submissions\""))));
    }
    @Test public void adminSitemapIncludesImplementedAdminRoutesAndPendingFunctions() throws Exception {
        mvc.perform(get("/sitemap").with(authentication(member("a","Test",MemberRole.ADMIN))))
            .andExpect(status().isOk()).andExpect(content().string(containsString("href=\"/admin/profile-submissions\"")))
            .andExpect(content().string(containsString("href=\"/admin/voucher-categories\"")))
            .andExpect(content().string(containsString("href=\"/admin/notification-templates\"")))
            .andExpect(content().string(containsString("href=\"/admin/match-requests\"")))
            .andExpect(content().string(containsString("매칭 내역")))
            .andExpect(content().string(not(containsString("매칭 내역·정정"))))
            .andExpect(content().string(containsString("href=\"/admin/voucher-eligible-users\"")))
            .andExpect(content().string(containsString("지원 대상자 명단")))
            .andExpect(content().string(containsString("href=\"/admin/activity-reviews\"")))
            .andExpect(content().string(containsString("href=\"/admin/notification-dispatches\"")))
            .andExpect(content().string(not(containsString("href=\"/user/children\""))));
    }
    @Test public void multiRoleSitemapListsOnlyGrantedRoleSections() throws Exception {
        mvc.perform(get("/sitemap").with(authentication(member("both","Test",MemberRole.USER,MemberRole.CAREGIVER))))
            .andExpect(status().isOk()).andExpect(content().string(containsString("이용자 서비스")))
            .andExpect(content().string(containsString("돌보미 서비스")))
            .andExpect(content().string(not(containsString("관리자 서비스"))));
    }
    @Test public void workspaceAndCommonHeaderLinkToWorkingNavigation() throws Exception {
        mvc.perform(get("/user").with(authentication(member("u","Test",MemberRole.USER))))
            .andExpect(status().isOk()).andExpect(content().string(containsString("href=\"/sitemap\"")))
            .andExpect(content().string(containsString("href=\"/account/consents\"")))
            .andExpect(content().string(not(containsString("<span>돌봄·아이정보</span>"))));
    }
    @Test public void visibilityPageWithoutPersistenceShowsUnavailableAndNoEditableRoot()throws Exception{
        mvc.perform(get("/admin/profile-visibility").with(authentication(member("a","Test",MemberRole.ADMIN))))
            .andExpect(status().isServiceUnavailable()).andExpect(content().string(not(containsString("data-profile-visibility"))));
    }

    @Test public void amountRulesApiDoesNotRedirectOrLeakSessionDetails() throws Exception {
        String list="/api/admin/voucher-categories/amt-web/amount-rules";
        String detail=list+"/00000000-0000-4000-8000-000000000099";
        for(String path:new String[]{list,detail}){
            mvc.perform(get(path))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")))
                .andExpect(content().string(not(containsString("JSESSIONID"))));
        }
        mvc.perform(post(list).with(csrf()).contentType("application/json").content("{\"amount\":1}"))
            .andExpect(status().isUnauthorized()).andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(delete(detail).with(csrf()))
            .andExpect(status().isUnauthorized()).andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(get(list).with(authentication(member("u","Test",MemberRole.USER))))
            .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
    }

    @Test public void careDemandSnapshotApiDoesNotRedirectOrLeakSessionDetails() throws Exception {
        String list="/api/care-demands/00000000-0000-4000-8000-000000000021/snapshots";
        String detail=list+"/00000000-0000-4000-8000-000000000022";
        for(String path:new String[]{list,detail}){
            mvc.perform(get(path))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")))
                .andExpect(content().string(not(containsString("JSESSIONID"))));
            mvc.perform(get(path).with(user("forged").roles("USER")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(containsString("ACCESS_DENIED")));
            mvc.perform(get(path).with(authentication(member("c","Test",MemberRole.CAREGIVER))))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("ACCESS_DENIED")));
        }
        mvc.perform(get("/api/care-demands").with(authentication(member("c","Test",MemberRole.CAREGIVER))))
            .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
    }

    @Test public void childrenAndCareDemandExactPathsRejectCaregiverIncludingTrailingSlash() throws Exception {
        org.springframework.security.core.Authentication caregiver=member("c-exact","Test",MemberRole.CAREGIVER);
        for(String path:new String[]{"/api/children","/api/children/","/api/care-demands","/api/care-demands/"})
            mvc.perform(get(path).with(authentication(caregiver))).andExpect(status().isForbidden())
                .andExpect(content().string(containsString("ACCESS_DENIED")));
    }

    @Test public void matchRequestApiRejectsAnonymousAndNonUserAtUrlWithoutPersistence() throws Exception {
        String list="/api/match-requests",detail=list+"/00000000-0000-4000-8000-000000000051";
        for(String path:new String[]{list,detail}){
            mvc.perform(get(path))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
            mvc.perform(get(path).with(authentication(member("c","Test",MemberRole.CAREGIVER))))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(containsString("ACCESS_DENIED")));
        }
        mvc.perform(post(list).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isUnauthorized()).andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(get(list+"/").with(authentication(member("c-slash","Test",MemberRole.CAREGIVER))))
            .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
    }

    @Test public void childrenUrlAclKeepsJsonAuthenticationCsrfAndContextPathBoundaries() throws Exception {
        String list="/api/children",detail=list+"/00000000-0000-4000-8000-000000000043";
        for(String path:new String[]{list,list+"/form-policy",detail})
            mvc.perform(get(path)).andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("Location"))
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(post(list).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isUnauthorized()).andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(put(detail).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isUnauthorized()).andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(delete(detail).with(csrf())).andExpect(status().isUnauthorized())
            .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
        mvc.perform(post(list).with(authentication(member("u","Synthetic",MemberRole.USER))).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
        mvc.perform(get("/gcare"+detail).contextPath("/gcare").servletPath(detail)
            .with(authentication(member("c","Synthetic",MemberRole.CAREGIVER))))
            .andExpect(status().isForbidden()).andExpect(content().string(containsString("ACCESS_DENIED")));
        mvc.perform(get("/gcare"+list).contextPath("/gcare").servletPath(list))
            .andExpect(status().isUnauthorized()).andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
    }

    @Test public void ownConsentsApiRejectsAnonymousWithoutRedirect() throws Exception {
        mvc.perform(get("/api/me/consents"))
            .andExpect(status().isUnauthorized())
            .andExpect(header().doesNotExist("Location"))
            .andExpect(content().contentTypeCompatibleWith("application/json"))
            .andExpect(content().string(containsString("AUTHENTICATION_REQUIRED")));
    }

}

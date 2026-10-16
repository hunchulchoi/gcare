package kr.gcare.web;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberRole;
import kr.gcare.support.TestMembers;
import org.junit.Before;
import org.junit.Test;
import org.springframework.security.core.Authentication;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

public class NavigationCatalogTest {
    private NavigationCatalog catalog;

    @Before
    public void setUp() {
        catalog = new NavigationCatalog(new AccessPolicy());
    }

    @Test
    public void userLinksContainImplementedRoutesAndExcludePendingOnes() {
        Map<String, String> links = catalog.linksFor(MemberRole.USER);
        assertThat(links, hasEntry("동의 관리", "/account/consents"));
        assertThat(links, hasEntry("아이정보 관리", "/user/children"));
        assertThat(links, hasEntry("돌봄 수요 관리", "/user/care-demands"));

        // Unimplemented menus must not have links
        assertThat(links, hasEntry("돌보미 찾기", "/user/caregivers"));
        assertThat(links, hasEntry("관심 돌보미", "/user/favorite-caregivers"));
        assertThat(links, hasEntry("신청 내역", "/user/match-requests"));
        assertThat(links, hasEntry("만족도·후기", "/user/satisfaction-reviews"));
        assertThat(links, hasEntry("바우처 청구", "/user/voucher-claims"));
        assertThat(links, hasEntry("입금계좌 관리", "/user/voucher-account"));
        assertThat(catalog.menusFor(MemberRole.USER), hasItems("바우처 청구", "입금계좌 관리"));
    }

    @Test
    public void caregiverLinksContainImplementedRoutesAndExcludePendingOnes() {
        Map<String, String> links = catalog.linksFor(MemberRole.CAREGIVER);
        assertThat(links, hasEntry("동의 관리", "/account/consents"));
        assertThat(links, hasEntry("프로필·심사", "/caregiver/profile"));
        assertThat(links, hasEntry("증빙 관리", "/caregiver/credentials"));
        assertThat(links, hasEntry("일정 캘린더", "/caregiver/calendar"));

        // Unimplemented menus must not have links
        assertThat(links, hasEntry("받은 신청", "/caregiver/match-requests"));
        assertThat(links, hasEntry("활동 실적", "/caregiver/activity-reports"));
        assertThat(catalog.linksFor(MemberRole.USER), hasEntry("만족도·후기", "/user/satisfaction-reviews"));
    }

    @Test
    public void adminLinksContainImplementedRoutesAndExcludePendingOnes() {
        Map<String, String> links = catalog.linksFor(MemberRole.ADMIN);
        assertThat(links, hasEntry("동의 이력", "/admin/consents"));
        assertThat(links, hasEntry("돌보미 심사", "/admin/profile-submissions"));
        assertThat(links, hasEntry("심사 기준·공개 범위", "/admin/review-categories"));
        assertThat(links, hasEntry("돌보미 일정", "/admin/calendar"));
        assertThat(links, hasEntry("프로필 공개 범위", "/admin/profile-visibility"));
        assertThat(links, hasEntry("바우처 지원 분류·금액규칙", "/admin/voucher-categories"));
        assertThat(links, hasEntry("발송 업무 이벤트", "/admin/notification-events"));
        assertThat(links, hasEntry("발송 템플릿 작성본", "/admin/notification-templates"));

        // Unimplemented menus must not have links
        assertThat(links, hasEntry("돌보미 현황", "/admin/caregivers"));
        assertThat(links, hasEntry("심사 만료자", "/admin/review-expiries"));
        assertThat(links, hasEntry("수요자 현황", "/admin/care-users"));
        assertThat(links, hasEntry("매칭 내역", "/admin/match-requests"));
        assertThat(catalog.menusFor(MemberRole.ADMIN), hasItem("매칭 내역"));
        assertThat(catalog.menusFor(MemberRole.ADMIN), not(hasItem("매칭 내역·정정")));
        assertThat(links, hasEntry("지원 대상자 명단", "/admin/voucher-eligible-users"));
        assertThat(links, hasEntry("바우처 청구 현황", "/admin/voucher-claims"));
        assertThat(catalog.menusFor(MemberRole.ADMIN), hasItem("지원 대상자 명단"));
        assertThat(catalog.menusFor(MemberRole.USER), not(hasItem("지원 대상자 명단")));
        assertThat(catalog.linksFor(MemberRole.USER).containsValue("/admin/voucher-eligible-users"), is(false));
        assertThat(links, hasEntry("활동 실적·만족도·후기", "/admin/activity-reviews"));
        assertThat(catalog.menusFor(MemberRole.ADMIN), hasItem("활동 실적·만족도·후기"));
        assertThat(catalog.linksFor(MemberRole.USER).containsValue("/admin/activity-reviews"), is(false));
        assertThat(catalog.linksFor(MemberRole.CAREGIVER).containsValue("/admin/activity-reviews"), is(false));
        assertThat(catalog.menusFor(MemberRole.ADMIN), hasItem("바우처 청구 현황"));
        assertThat(catalog.linksFor(MemberRole.USER).containsValue("/admin/voucher-claims"), is(false));
        assertThat(catalog.linksFor(MemberRole.CAREGIVER).containsValue("/admin/voucher-claims"), is(false));
        assertThat(links, hasEntry("운영 통계·엑셀", "/admin/statistics"));
        assertThat(catalog.linksFor(MemberRole.USER).containsValue("/admin/statistics"), is(false));
        assertThat(catalog.linksFor(MemberRole.CAREGIVER).containsValue("/admin/statistics"), is(false));
        assertThat(links, hasEntry("알림 발송 이력", "/admin/notification-dispatches"));
        assertThat(catalog.menusFor(MemberRole.ADMIN), hasItem("알림 발송 이력"));
        assertThat(catalog.linksFor(MemberRole.USER).containsValue("/admin/notification-dispatches"), is(false));
        assertThat(catalog.linksFor(MemberRole.CAREGIVER).containsValue("/admin/notification-dispatches"), is(false));
    }

    @Test
    public void sectionsForUserIncludesChildManagementAndImplementedLinks() {
        Authentication auth = TestMembers.member("u1", "이용자", MemberRole.USER);
        List<Map<String, Object>> sections = catalog.sectionsFor(auth);
        assertThat(sections, hasSize(1));

        Map<String, Object> section = sections.get(0);
        assertThat(section.get("label"), is("이용자"));
        assertThat(section.get("path"), is("/user"));
        assertThat(section.get("childManagement"), is(true));

        @SuppressWarnings("unchecked")
        Map<String, String> menuLinks = (Map<String, String>) section.get("menuLinks");
        assertThat(menuLinks, hasEntry("동의 관리", "/account/consents"));
        assertThat(menuLinks, hasEntry("아이정보 관리", "/user/children"));
        assertThat(menuLinks, hasEntry("돌봄 수요 관리", "/user/care-demands"));
        assertThat(menuLinks, hasEntry("신청 내역", "/user/match-requests"));
    }

    @Test
    public void userNavigationProvidesConsistentCareDemandPathway() {
        Map<String, String> userLinks = catalog.linksFor(MemberRole.USER);
        assertThat(userLinks, hasEntry("돌봄 수요 관리", "/user/care-demands"));

        List<String> userMenus = catalog.menusFor(MemberRole.USER);
        assertThat(userMenus, hasItem("돌봄·아이정보"));

        // Confirm unlinked menus remain without paths
        for (String pending : Arrays.asList("준비 중 메뉴")) {
            assertThat(userLinks.containsKey(pending), is(false));
        }
    }
    @Test
    public void adminSitemapUsesAmountRuleLabelAndCategoryEntryPoint() {
        String label="바우처 지원 분류·금액규칙";
        Authentication auth=TestMembers.member("a1","관리자",MemberRole.ADMIN);
        Map<String,Object> section=catalog.sectionsFor(auth).get(0);
        @SuppressWarnings("unchecked") List<String> menus=(List<String>)section.get("menus");
        @SuppressWarnings("unchecked") Map<String,String> links=(Map<String,String>)section.get("menuLinks");
        assertThat(menus,hasItem(label));
        assertThat(links,hasEntry(label,"/admin/voucher-categories"));
        assertThat(menus,not(hasItem("바우처 대상·지원 기준")));
        assertThat(catalog.menusFor(MemberRole.USER),not(hasItem(label)));
        assertThat(catalog.menusFor(MemberRole.CAREGIVER),not(hasItem(label)));
    }


    @Test
    @SuppressWarnings("unchecked")
    public void headerMenusGroupEveryLinkedMenuOnceForEachRole() {
        for (MemberRole role : MemberRole.values()) {
            List<Map<String, Object>> groups = catalog.headerMenusFor(TestMembers.member("m-" + role, "회원", role));
            List<String> paths = new java.util.ArrayList<>();
            for (Map<String, Object> group : groups) {
                assertThat((String) group.get("label"), not(isEmptyOrNullString()));
                for (Map<String, String> item : (List<Map<String, String>>) group.get("items")) paths.add(item.get("path"));
            }
            assertThat(paths, containsInAnyOrder(catalog.linksFor(role).values().toArray()));
        }
        List<Map<String, Object>> admin = catalog.headerMenusFor(TestMembers.member("a2", "관리자", MemberRole.ADMIN));
        assertThat(admin.stream().map(group -> group.get("label")).collect(java.util.stream.Collectors.toList()),
            contains("돌보미 관리", "매칭·이용", "바우처", "알림·통계"));
        assertThat(catalog.headerMenusFor(null), empty());
    }

    @Test
    public void trailFollowsServiceHomeGroupAndMenuAndMarksTheCurrentPage() {
        Authentication user = TestMembers.member("t-user", "회원", MemberRole.USER);
        List<Map<String, String>> trail = catalog.trailFor(user, "/user/children");
        assertThat(trail.stream().map(e -> e.get("label")).collect(java.util.stream.Collectors.toList()),
            contains("이용자 서비스", "돌봄 신청", "아이정보 관리"));
        assertThat(trail.get(0).get("path"), is("/user"));
        assertThat(trail.get(1).get("path"), is(""));
        assertThat(trail.get(2).get("current"), is("true"));
        List<Map<String, String>> deeper = catalog.trailFor(user, "/user/care-demands/5/snapshots");
        assertThat(deeper.get(deeper.size() - 1).get("label"), is("돌봄 수요 관리"));
        assertThat(deeper.get(deeper.size() - 1).get("path"), is("/user/care-demands"));
        assertThat(deeper.get(deeper.size() - 1).containsKey("current"), is(false));
    }

    @Test
    public void trailIsEmptyForUnknownPathsOtherRolesAndAnonymousVisitors() {
        assertThat(catalog.trailFor(TestMembers.member("t-user2", "회원", MemberRole.USER), "/account"), empty());
        assertThat(catalog.trailFor(TestMembers.member("t-user3", "회원", MemberRole.USER), "/admin/statistics"), empty());
        assertThat(catalog.trailFor(null, "/user/children"), empty());
    }
}

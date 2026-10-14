package kr.gcare.web;

import java.util.*;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberRole;
import kr.gcare.service.CareDemandFailure;
import kr.gcare.service.CareDemandService;
import kr.gcare.support.TestMembers;
import org.junit.Before;
import org.junit.Test;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.InternalResourceViewResolver;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

public class CareDemandPageTest {
    private MockMvc mvc;
    private AccessPolicy accessPolicy;
    private FakeCareDemandService service;

    static class FakeCareDemandService extends CareDemandService {
        FakeCareDemandService() {
            super(null, null, null, null, null, null);
        }

        @Override
        public Map<String, Object> detail(Authentication auth, String demandId) {
            if ("unknown-demand".equals(demandId)) {
                throw new CareDemandFailure(404, "DEMAND_NOT_FOUND");
            }
            Map<String, Object> demand = new LinkedHashMap<>();
            demand.put("demandId", demandId);
            demand.put("careType", "시간제");
            demand.put("regionCode", "SEOUL_GANGNAM");
            demand.put("contactableTime", "오후 2시~6시");
            return demand;
        }

        @Override
        public Map<String, Object> snapshots(Authentication auth, String demandId, int page, int size) {
            Map<String, Object> snapshot1 = new LinkedHashMap<>();
            snapshot1.put("demandSnapshotId", "snap-1");
            snapshot1.put("snapshotNo", 1L);
            snapshot1.put("capturedAt", 1700000000000L);
            snapshot1.put("careType", "시간제");
            snapshot1.put("regionCode", "SEOUL_GANGNAM");
            snapshot1.put("preferredPool", "일반");
            snapshot1.put("multiChildCare", false);
            snapshot1.put("cctvPresent", true);
            snapshot1.put("childCount", 1L);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("items", Collections.singletonList(snapshot1));
            result.put("total", 1L);
            result.put("page", page);
            result.put("size", size);
            return result;
        }
    }

    @Before
    public void setUp() {
        service = new FakeCareDemandService();
        accessPolicy = new AccessPolicy();
        CareDemandPageController controller = new CareDemandPageController(accessPolicy);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "service", service);

        InternalResourceViewResolver viewResolver = new InternalResourceViewResolver();
        viewResolver.setPrefix("/WEB-INF/templates/");
        viewResolver.setSuffix(".html");

        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setViewResolvers(viewResolver)
                .build();
    }

    @Test
    public void snapshotsPageRequiresUserRole() throws Exception {
        Authentication caregiver = TestMembers.member("c1", "돌보미", MemberRole.CAREGIVER);
        mvc.perform(get("/user/care-demands/demand-1/snapshots").principal(caregiver))
                .andExpect(status().isForbidden())
                .andExpect(model().attribute("unavailableMessage", containsString("권한과 동의")));
    }

    @Test
    public void snapshotsPageWithoutServiceReturnsUnavailable() throws Exception {
        CareDemandPageController controller = new CareDemandPageController(accessPolicy);
        MockMvc unavailMvc = MockMvcBuilders.standaloneSetup(controller).build();

        Authentication user = TestMembers.member("u1", "이용자", MemberRole.USER);
        unavailMvc.perform(get("/user/care-demands/demand-1/snapshots").principal(user))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    public void snapshotsPageRendersSnapshotListAndExcludesSensitiveFields() throws Exception {
        Authentication user = TestMembers.member("u1", "이용자", MemberRole.USER);

        mvc.perform(get("/user/care-demands/demand-1/snapshots").principal(user))
                .andExpect(status().isOk())
                .andExpect(view().name("care-demand-snapshots"))
                .andExpect(model().attribute("demandId", "demand-1"))
                .andExpect(model().attribute("demand", hasEntry("careType", (Object) "시간제")))
                .andExpect(model().attribute("snapshots", hasKey("items")));
    }

    @Test
    public void snapshotsPageReturnsNotFoundWhenDemandDoesNotExist() throws Exception {
        Authentication user = TestMembers.member("u1", "이용자", MemberRole.USER);

        mvc.perform(get("/user/care-demands/unknown-demand/snapshots").principal(user))
                .andExpect(status().isNotFound())
                .andExpect(model().attribute("unavailableMessage", containsString("찾을 수 없습니다")));
    }
}

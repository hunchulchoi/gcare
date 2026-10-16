package kr.gcare.web;

import java.sql.Timestamp;
import javax.sql.DataSource;
import kr.gcare.config.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.ConsentService;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.*;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringJUnit4ClassRunner.class) @WebAppConfiguration @ActiveProfiles("persistence")
@ContextConfiguration(classes={PersistenceTestConfig.class,SecurityConfig.class,WebConfig.class})
public class SatisfactionReviewPageTest {
    @Autowired private WebApplicationContext context;
    @Autowired private DataSource dataSource;
    @Autowired private ConsentService consents;
    private MockMvc mvc;
    private final Authentication user=member("review-page-owner","Synthetic",MemberRole.USER);
    @Before public void setup(){
        JdbcTemplate jdbc=new JdbcTemplate(dataSource);
        jdbc.update("delete from gcare_consent_history");jdbc.update("delete from gcare_consent");jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms",1,"Test","Synthetic",true,"USER",true,new Timestamp(0));
        consents.changeOwn(user,"terms",1,ConsentState.AGREED,-1L);
        mvc=webAppContextSetup(context).apply(springSecurity()).build();
    }
    @Test public void userGetsOwnMatchingTableAndSafeReviewForm()throws Exception {
        mvc.perform(get("/user/satisfaction-reviews").with(authentication(user)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(view().name("satisfaction-reviews"))
            .andExpect(content().string(containsString("<section data-satisfaction-reviews")))
            .andExpect(content().string(containsString("data-list-url=\"/api/match-requests\"")))
            .andExpect(content().string(containsString("data-review-base-url=\"/api/user/match-requests\"")))
            .andExpect(content().string(containsString("@tanstack/table-core@8.21.3")))
            .andExpect(content().string(containsString("/satisfaction-review")))
            .andExpect(content().string(containsString("name=\"usageFlag\"")))
            .andExpect(content().string(containsString("name=\"score\""))).andExpect(content().string(containsString("name=\"reviewText\"")))
            .andExpect(content().string(containsString("name=\"unusedReasonCode\""))).andExpect(content().string(containsString("후기와 미이용 사유는 선택 입력입니다")))
            .andExpect(content().string(not(containsString("hx-confirm")))).andExpect(content().string(not(containsString("alert("))))
            .andExpect(content().string(not(containsString("confirm(")))).andExpect(content().string(not(containsString("bootstrap"))))
            .andExpect(content().string(not(containsString("addressDetail")))).andExpect(content().string(not(containsString("childPayload"))))
            .andExpect(mainContent(not(containsString("href=\"/user/voucher"))));
    }
    @Test public void reviewFormLivesInAKrdsModalInsteadOfBelowTheTable()throws Exception {
        mvc.perform(get("/user/satisfaction-reviews").with(authentication(user)))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("<section data-review-modal class=\"krds-modal record-modal\" role=\"dialog\" aria-modal=\"true\" aria-labelledby=\"review-modal-title\"")))
            .andExpect(content().string(containsString("data-review-modal-title")))
            .andExpect(content().string(containsString("data-review-cancel"))).andExpect(content().string(containsString("data-review-edit")))
            .andExpect(content().string(containsString("form=\"review-form\""))).andExpect(content().string(containsString("ico-popup-close")))
            .andExpect(content().string(containsString("data-review-feedback")))
            .andExpect(content().string(not(containsString("data-review-reload")))).andExpect(content().string(not(containsString("선택한 신청의 후기"))))
            .andExpect(content().string(not(containsString(" style=\""))));
    }
    @Test public void pageRejectsAnonymousOtherRolesAndForgedUser()throws Exception {
        String path="/user/satisfaction-reviews";
        mvc.perform(get(path)).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(get(path).header("HX-Request","true")).andExpect(status().isUnauthorized());
        for(MemberRole role:new MemberRole[]{MemberRole.CAREGIVER,MemberRole.ADMIN})
            mvc.perform(get(path).with(authentication(member("other","Synthetic",role)))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(user("forged").roles("USER"))).andExpect(status().isForbidden());
    }
    @Test public void missingRequiredConsentDoesNotRenderWorkingTableOrForm()throws Exception {
        consents.changeOwn(user,"terms",1,ConsentState.WITHDRAWN,0L);
        mvc.perform(get("/user/satisfaction-reviews").with(authentication(user))).andExpect(status().isForbidden())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(content().string(not(containsString("<section data-satisfaction-reviews"))));
    }
    @Test public void userMenuAndSitemapLinkToReviews()throws Exception {
        for(String path:new String[]{"/user","/sitemap"})mvc.perform(get(path).with(authentication(user))).andExpect(status().isOk())
            .andExpect(content().string(containsString("href=\"/user/satisfaction-reviews\"")));
    }
    @Test public void missingPersistenceServicesReturnUnavailable()throws Exception {
        org.springframework.web.servlet.view.InternalResourceViewResolver views=new org.springframework.web.servlet.view.InternalResourceViewResolver();
        views.setPrefix("/WEB-INF/templates/");views.setSuffix(".html");
        org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new SatisfactionReviewPageController(new kr.gcare.security.AccessPolicy()))
            .setViewResolvers(views).build().perform(get("/user/satisfaction-reviews").principal(user))
            .andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(model().attributeExists("unavailableMessage"));
    }


    /** Applies a matcher to the page body only; the shared header menu links to every menu of the role. */
    private static org.springframework.test.web.servlet.ResultMatcher mainContent(org.hamcrest.Matcher<String> matcher) {
        return result -> {
            String html = result.getResponse().getContentAsString();
            org.hamcrest.MatcherAssert.assertThat(html.substring(html.indexOf("<main"), html.indexOf("</main>")), matcher);
        };
    }
}

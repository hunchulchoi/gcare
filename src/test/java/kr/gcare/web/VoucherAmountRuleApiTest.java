package kr.gcare.web;

import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import kr.gcare.config.SecurityConfig;
import kr.gcare.config.WebConfig;
import kr.gcare.security.MemberRole;
import kr.gcare.support.PersistenceTestConfig;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

@RunWith(SpringJUnit4ClassRunner.class)
@WebAppConfiguration
@ActiveProfiles("persistence")
@ContextConfiguration(classes = {PersistenceTestConfig.class, SecurityConfig.class, WebConfig.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class VoucherAmountRuleApiTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;
    private final ObjectMapper json = new ObjectMapper();
    private final Authentication admin = member("amount-admin", "Test", MemberRole.ADMIN);
    private final String categories = "/api/admin/voucher-categories";

    @Before
    public void setup() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    private void category(String code) throws Exception {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("name", "금액 분류");
        body.put("expectedRevision", -1L);
        mvc.perform(put(categories + "/" + code).with(authentication(admin)).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(body)))
            .andExpect(status().isCreated());
    }

    private String amountBody(long amount) throws Exception {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("amount", amount);
        return json.writeValueAsString(body);
    }

    @Test
    public void amountRulesAppendVersionsRejectInvalidAndArchiveWithoutMutatingHistory() throws Exception {
        category("amt-a");
        String rules = categories + "/amt-a/amount-rules";
        JsonNode first = json.readTree(mvc.perform(post(rules).with(authentication(admin)).with(csrf())
                .contentType("application/json").content(amountBody(10000)))
            .andExpect(status().isCreated())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andReturn().getResponse().getContentAsString());
        assertEquals(1, first.get("amountVersion").asInt());
        assertEquals(10000, first.get("amount").asLong());
        assertEquals("STORED", first.get("status").asText());
        assertFalse(first.get("effectiveForClaims").asBoolean());
        String ruleId = first.get("amountRuleId").asText();

        JsonNode second = json.readTree(mvc.perform(post(rules).with(authentication(admin)).with(csrf())
                .contentType("application/json").content(amountBody(15000)))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString());
        assertEquals(2, second.get("amountVersion").asInt());

        JsonNode list = json.readTree(mvc.perform(get(rules).with(authentication(admin)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(2, list.get("total").asInt());
        assertEquals(2, list.get("items").get(0).get("amountVersion").asInt());

        mvc.perform(post(rules).with(authentication(admin)).with(csrf())
                .contentType("application/json").content(amountBody(0)))
            .andExpect(status().isBadRequest());
        mvc.perform(post(rules).with(authentication(admin)).with(csrf())
                .contentType("application/json").content(amountBody(-1)))
            .andExpect(status().isBadRequest());

        mvc.perform(delete(rules + "/" + ruleId).with(authentication(admin)).with(csrf()))
            .andExpect(status().isNoContent());
        JsonNode archived = json.readTree(mvc.perform(get(rules + "/" + ruleId).with(authentication(admin)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("ARCHIVED", archived.get("status").asText());
        assertEquals(10000, archived.get("amount").asLong());

        JsonNode stored = json.readTree(mvc.perform(get(rules + "?status=STORED").with(authentication(admin)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1, stored.get("total").asInt());
        assertEquals(2, stored.get("items").get(0).get("amountVersion").asInt());
    }

    @Test
    public void amountRulesRequireAdminAndExistingCategory() throws Exception {
        String rules = categories + "/missing/amount-rules";
        mvc.perform(get(rules)).andExpect(status().isUnauthorized());
        mvc.perform(get(rules).with(authentication(member("u", "Test", MemberRole.USER))))
            .andExpect(status().isForbidden());
        mvc.perform(post(rules).with(authentication(admin)).with(csrf())
                .contentType("application/json").content(amountBody(1000)))
            .andExpect(status().isNotFound());
        category("amt-b");
        mvc.perform(post(categories + "/amt-b/amount-rules").with(authentication(admin))
                .contentType("application/json").content(amountBody(1000)))
            .andExpect(status().isForbidden());
    }
}

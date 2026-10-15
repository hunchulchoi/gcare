package kr.gcare.support;

import java.sql.Timestamp;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.ConsentService;
import org.springframework.core.env.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.*;
import org.springframework.web.context.WebApplicationContext;
import static kr.gcare.support.TestMembers.member;
import static org.junit.Assert.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/** Drives the real match API (children, demands, requests, decisions, confirmations) for lifecycle tests. */
public final class MatchFlowFixture {
    public final MockMvc mvc;
    public final JdbcTemplate jdbc;
    public final ObjectMapper json = new ObjectMapper();
    public final Authentication user = member("flow-owner", "Test", MemberRole.USER);
    private final WebApplicationContext context;
    private final ConsentService consents;
    private ApprovedCaregiverFixture caregivers;
    private final Map<String, Authentication> actors = new HashMap<>();

    public MatchFlowFixture(WebApplicationContext context, JdbcTemplate jdbc) {
        this.context = context;
        this.jdbc = jdbc;
        this.consents = context.getBean(ConsentService.class);
        this.mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    public void setUp() {
        tearDown();
        jdbc.update("delete from gcare_consent_history");
        jdbc.update("delete from gcare_consent");
        jdbc.update("delete from gcare_consent_document");
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "terms", 1, "Test", "Synthetic", true, "USER", true, new Timestamp(0));
        consents.changeOwn(user, "terms", 1, ConsentState.AGREED, -1L);
        jdbc.update("insert into gcare_consent_document (item_code,document_version,title,body,required,audience,published,effective_at) values(?,?,?,?,?,?,?,?)",
            "caregiver-terms", 1, "Test", "Synthetic", true, "CAREGIVER", true, new Timestamp(0));
        Map<String, Object> policy = new HashMap<>();
        policy.put("gcare.demand.required-fields", "NONE");
        policy.put("gcare.child.required-fields", "NONE");
        ((ConfigurableEnvironment) context.getEnvironment()).getPropertySources().addFirst(new MapPropertySource("flow-test-policy", policy));
        caregivers = new ApprovedCaregiverFixture(context, jdbc);
        caregivers.clearData();
    }

    public void tearDown() {
        actors.clear();
        for (String table : Arrays.asList("gcare_voucher_claim_usage_lock", "gcare_work_note", "gcare_notification_attempt", "gcare_notification_dispatch", "gcare_notification_event",
                "gcare_match_confirmed_schedule", "gcare_match_event", "gcare_match_request_child", "gcare_match_request", "gcare_demand_child_snapshot",
                "gcare_care_demand_snapshot", "gcare_demand_child", "gcare_care_demand", "gcare_child"))
            if (!jdbc.queryForList("select table_name from information_schema.tables where table_name=?", table.toUpperCase(Locale.ROOT)).isEmpty()) jdbc.update("delete from " + table);
        if (!jdbc.queryForList("select table_name from information_schema.tables where table_name=?", "GCARE_ADMIN_AUDIT").isEmpty())
            jdbc.update("delete from gcare_admin_audit where entity_type='MATCH_REQUEST'");
        ((ConfigurableEnvironment) context.getEnvironment()).getPropertySources().remove("flow-test-policy");
        if (caregivers != null) { caregivers.cleanup(); caregivers = null; }
    }

    /** The caregiver's authentication; consent is recorded once per caregiver. */
    public Authentication caregiver(String id) {
        Authentication known = actors.get(id);
        if (known != null) return known;
        Authentication actor = member(id, "Synthetic", MemberRole.CAREGIVER);
        consents.changeOwn(actor, "caregiver-terms", 1, ConsentState.AGREED, -1L);
        actors.put(id, actor);
        return actor;
    }

    public String child() throws Exception {
        MvcResult r = mvc.perform(post("/api/children").with(authentication(user)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString())
            .contentType("application/json").content("{\"writeStatus\":\"COMPLETE\",\"expectedRevision\":-1}")).andExpect(status().isCreated()).andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("childId").asText();
    }

    public String snapshotAt(long start, long end, String... children) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("writeStatus", "COMPLETE"); body.put("expectedRevision", -1);
        body.put("careStartAt", start); body.put("careEndAt", end); body.put("multiChildCare", children.length > 1); body.put("childIds", Arrays.asList(children));
        MvcResult r = mvc.perform(post("/api/care-demands").with(authentication(user)).with(csrf()).header("Idempotency-Key", UUID.randomUUID().toString())
            .contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isCreated()).andReturn();
        String id = json.readTree(r.getResponse().getContentAsString()).get("demandId").asText();
        return jdbc.queryForObject("select demand_snapshot_id from gcare_care_demand_snapshot where demand_id=?", String.class, id);
    }

    /** Requests the caregiver (approved as a caregiver) for the snapshot and returns the match request id. */
    public String request(String snapshot, String caregiverId) throws Exception {
        caregivers.approve(caregiverId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("demandSnapshotId", snapshot); body.put("caregiverId", caregiverId);
        MvcResult r = mvc.perform(post("/api/match-requests").with(authentication(user)).with(csrf()).contentType("application/json").content(json.writeValueAsString(body)))
            .andExpect(status().isCreated()).andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("matchRequestId").asText();
    }

    public MvcResult decide(Authentication actor, String id, String action, int expected) throws Exception {
        return mvc.perform(post("/api/caregiver/match-requests/" + id + "/" + action).with(authentication(actor)).with(csrf())).andExpect(status().is(expected)).andReturn();
    }

    public MvcResult confirm(Authentication actor, String id, boolean caregiverSide, int expected) throws Exception {
        return mvc.perform(post((caregiverSide ? "/api/caregiver" : "/api") + "/match-requests/" + id + "/confirm").with(authentication(actor)).with(csrf()))
            .andExpect(status().is(expected)).andReturn();
    }

    /** Request -> caregiver approval -> both confirmations; returns the CONFIRMED request id. */
    public String confirmed(String snapshot, String caregiverId) throws Exception {
        String id = request(snapshot, caregiverId);
        Authentication actor = caregiver(caregiverId);
        decide(actor, id, "approve", 200);
        confirm(user, id, false, 200);
        confirm(actor, id, true, 200);
        assertEquals("CONFIRMED", jdbc.queryForObject("select status from gcare_match_request where match_request_id=?", String.class, id));
        return id;
    }

    public JsonNode body(MvcResult result) throws Exception { return json.readTree(result.getResponse().getContentAsString()); }

    public int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args).intValue(); }
}

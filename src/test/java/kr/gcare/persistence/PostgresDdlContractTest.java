package kr.gcare.persistence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.gcare.support.PostgresDdlGenerator;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Contract for the PostgreSQL baseline migration. The DDL is generated from the JPA metadata in
 * the test (no DB connection) so mapping changes and the committed V1 file stay in sync.
 */
public class PostgresDdlContractTest {
    private static final String BASELINE = "db/migration/postgresql/V1__baseline.sql";
    private static String ddl;

    @BeforeClass
    public static void generate() throws Exception {
        ddl = PostgresDdlGenerator.script();
    }

    @Test
    public void largeObjectColumnsAreNotUsed() {
        assertFalse("PostgreSQL oid/large-object columns must not be generated:\n" + lines(" oid"),
            Pattern.compile("\\boid\\b").matcher(ddl).find());
    }

    @Test
    public void encryptedPayloadsAreByteaAndTextIsVarchar() {
        assertTrue(ddl.contains("content_enc bytea not null"));
        assertTrue(ddl.contains("body_enc bytea not null"));
        assertTrue(ddl.contains("body text not null"));
    }

    @Test
    public void namedConstraintsExist() {
        for (String name : Arrays.asList("uk_match_confirmed_schedule", "uk_voucher_claim_item_usage",
                "uk_voucher_payout_sequence", "uk_voucher_payout_request", "uk_notification_dispatch_target",
                "uk_notification_attempt_no", "uk_work_note_request", "uk_image_derivative_variant",
                "uk_profile_working_profile")) {
            assertTrue("missing " + name, ddl.contains(name));
        }
        assertTrue(ddl.contains("create table gcare_voucher_claim_usage_lock"));
        assertTrue(ddl.contains("primary key (match_request_id)"));
    }

    @Test
    public void timestampsStayWallClockUtc() {
        assertFalse(ddl.contains("timestamptz"));
        assertFalse(ddl.contains("with time zone"));
    }

    @Test
    public void committedBaselineMatchesEntityMetadata() throws Exception {
        String committed = new String(Files.readAllBytes(Paths.get(BASELINE)), StandardCharsets.UTF_8);
        assertEquals("Regenerate with the command in docs/persistence.md", ddl.trim(), committed.trim());
    }

    private static String lines(String needle) {
        StringBuilder sb = new StringBuilder();
        Matcher m = Pattern.compile("(?m)^.*" + Pattern.quote(needle) + ".*$").matcher(ddl);
        while (m.find()) sb.append(m.group()).append('\n');
        return sb.toString();
    }
}

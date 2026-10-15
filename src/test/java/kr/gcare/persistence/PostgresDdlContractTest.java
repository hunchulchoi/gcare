package kr.gcare.persistence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.gcare.support.DdlSchemaModel;
import kr.gcare.support.PostgresDdlGenerator;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Contract for the PostgreSQL baseline migration. The DDL is generated from the JPA metadata in
 * the test (no DB connection) and compared with the cumulative V1..Vn migrations, so every
 * mapping change needs a new versioned migration while the applied V1 stays frozen.
 */
public class PostgresDdlContractTest {
    private static final String MIGRATIONS = "db/migration/postgresql";
    private static final String BASELINE = MIGRATIONS + "/V1__baseline.sql";
    private static final String BASELINE_SHA256 = "9e52a6db87b4330f64e2758fa1799c812579cfb19cd91f20b5f4d21fa73e4cf2";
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
    public void appliedBaselineIsFrozen() throws Exception {
        byte[] committed = Files.readAllBytes(Paths.get(BASELINE));
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(committed)) hex.append(String.format("%02x", b));
        assertEquals("V1 is applied to stage (ICARE-54). Add a new V<n>__*.sql instead of editing it.",
            BASELINE_SHA256, hex.toString());
    }

    @Test
    public void cumulativeMigrationsMatchEntityMetadata() throws Exception {
        DdlSchemaModel expected = DdlSchemaModel.of(PostgresDdlGenerator.statements());
        DdlSchemaModel actual = DdlSchemaModel.of(migrationStatements());
        assertEquals("tables/columns: add a V<n>__*.sql migration (docs/persistence.md)", expected.tables, actual.tables);
        assertEquals("constraints: add a V<n>__*.sql migration (docs/persistence.md)", expected.constraints, actual.constraints);
        assertEquals("indexes: add a V<n>__*.sql migration (docs/persistence.md)", expected.indexes, actual.indexes);
    }

    @Test
    public void migrationVersionsAreUniqueAndContiguous() throws Exception {
        List<Integer> versions = new ArrayList<>();
        for (Path file : migrationFiles()) versions.add(version(file));
        for (int i = 0; i < versions.size(); i++) assertEquals("migration versions must be 1..n without gaps", Integer.valueOf(i + 1), versions.get(i));
    }

    private static List<String> migrationStatements() throws Exception {
        List<String> statements = new ArrayList<>();
        for (Path file : migrationFiles())
            statements.addAll(DdlSchemaModel.split(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)));
        return statements;
    }

    private static List<Path> migrationFiles() throws Exception {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(Paths.get(MIGRATIONS), "V*__*.sql")) {
            for (Path file : stream) files.add(file);
        }
        files.sort(Comparator.comparingInt(PostgresDdlContractTest::version));
        return files;
    }

    private static int version(Path file) {
        String name = file.getFileName().toString();
        return Integer.parseInt(name.substring(1, name.indexOf("__")));
    }

    private static String lines(String needle) {
        StringBuilder sb = new StringBuilder();
        Matcher m = Pattern.compile("(?m)^.*" + Pattern.quote(needle) + ".*$").matcher(ddl);
        while (m.find()) sb.append(m.group()).append('\n');
        return sb.toString();
    }
}

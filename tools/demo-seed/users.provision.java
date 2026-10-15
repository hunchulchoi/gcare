import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Calendar;
import java.util.TimeZone;
import kr.gcare.security.LocalPasswordHashTool;

/** Binds a local USER account. Password and display name arrive on stdin and are not printed. */
final class UsersProvision {
    private UsersProvision() { }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) fail("usage");
        Class.forName("org.postgresql.Driver");
        String url = env("GCARE_JDBC_URL");
        String user = env("GCARE_JDBC_USER");
        String password = env("GCARE_JDBC_PASSWORD");
        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            connection.setAutoCommit(false);
            if ("check".equals(args[0]) && args.length == 2) {
                System.out.println(exists(connection, args[1]) ? "exists" : "missing");
                connection.rollback();
                return;
            }
            if (!"insert".equals(args[0]) || args.length != 3) fail("usage");
            BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            String secret = reader.readLine();
            String displayName = reader.readLine();
            if (secret == null || secret.isEmpty() || displayName == null || displayName.isEmpty()) fail("input");
            if (exists(connection, args[1])) {
                connection.rollback();
                System.out.println("exists");
                return;
            }
            Timestamp now = Timestamp.from(Instant.now());
            Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            try (PreparedStatement account = connection.prepareStatement(
                    "insert into gcare_local_account (login_id, member_id, display_name, password_hash, enabled, created_at, updated_at) values (?,?,?,?,true,?,?)");
                 PreparedStatement role = connection.prepareStatement(
                    "insert into gcare_local_account_role (login_id, member_role) values (?, 'USER')")) {
                account.setString(1, args[1]);
                account.setString(2, args[2]);
                account.setString(3, displayName);
                account.setString(4, LocalPasswordHashTool.hash(secret.toCharArray()));
                account.setTimestamp(5, now, utc);
                account.setTimestamp(6, now, utc);
                account.executeUpdate();
                role.setString(1, args[1]);
                role.executeUpdate();
            }
            connection.commit();
            System.out.println("inserted");
        } catch (SQLException failure) {
            if ("23505".equals(failure.getSQLState())) {
                System.out.println("exists");
                return;
            }
            System.err.println(failure.getClass().getSimpleName() + " " + failure.getSQLState());
            System.exit(1);
        } catch (Exception failure) {
            System.err.println(failure.getClass().getSimpleName());
            System.exit(1);
        }
    }

    private static boolean exists(Connection connection, String loginId) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(
                "select 1 from gcare_local_account where login_id = ?")) {
            query.setString(1, loginId);
            try (ResultSet rows = query.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isEmpty()) fail("env");
        return value;
    }

    private static void fail(String code) {
        System.err.println(code);
        System.exit(1);
    }
}

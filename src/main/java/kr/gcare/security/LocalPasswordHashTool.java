package kr.gcare.security;

import java.io.Console;
import java.util.Arrays;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Prints a BCrypt hash for provisioning a local login account.
 * The password is read from the console without echo and is never written to output, files or logs.
 */
public final class LocalPasswordHashTool {
    private LocalPasswordHashTool() { }

    public static String hash(char[] password) {
        if (password == null || password.length == 0) throw new IllegalArgumentException("Password is required");
        return new BCryptPasswordEncoder().encode(new String(password));
    }

    public static void main(String[] args) {
        Console console = System.console();
        if (console == null) {
            System.err.println("An interactive console is required.");
            System.exit(2);
        }
        char[] first = console.readPassword("Password: ");
        char[] second = console.readPassword("Confirm password: ");
        try {
            if (first == null || !Arrays.equals(first, second)) {
                System.err.println("Passwords do not match.");
                System.exit(1);
            }
            System.out.println(hash(first));
        } finally {
            if (first != null) Arrays.fill(first, '\0');
            if (second != null) Arrays.fill(second, '\0');
        }
    }
}

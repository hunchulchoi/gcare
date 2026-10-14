package kr.gcare.security;

public class SensitiveDataException extends RuntimeException {
    public SensitiveDataException() {
        super("Sensitive data protection is unavailable");
    }
}

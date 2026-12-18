package bio.cosy.flnet.cli.base.deployment;

import bio.cosy.flnet.cli.base.env.SecretEnv;
import jakarta.validation.constraints.AssertTrue;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.validator.constraints.Range;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

/**
 * SMTP server of a deployment's Keycloak. Written to keycloak-secrets.env, the realm export reads the variables
 * when Keycloak imports the realm. Disabled (no variables written) while no host is set.
 */
@Getter
@Setter
public class SmtpConfig {

    private String host;
    @Range(min = 1, max = 65535, message = "The SMTP port must be between 1 and 65535.")
    private int port = SmtpTls.STARTTLS.getDefaultPort();
    private SmtpTls tls = SmtpTls.STARTTLS;
    private String from;
    // null: no authentication
    private String user;
    private String password;

    public boolean isEnabled() {
        return host != null && !host.isBlank();
    }

    public boolean isAuth() {
        return user != null && !user.isBlank();
    }

    public void disable() {
        host = null;
        user = null;
        password = null;
    }

    @AssertTrue(message = "SMTP is enabled, so the sender address (--smtp-from) is required.")
    boolean isFromSet() {
        return !isEnabled() || (from != null && !from.isBlank());
    }

    @AssertTrue(message = "SMTP authentication is enabled, so a password is required ($FLNET_SMTP_PASSWORD).")
    boolean isPasswordSet() {
        return !isEnabled() || !isAuth() || (password != null && !password.isBlank());
    }

    // docker compose interpolates '$' in env files and a line break ends the value
    @AssertTrue(message = "SMTP settings must not contain '$' or line breaks.")
    boolean isEnvSafe() {
        return Stream.of(host, from, user, password).allMatch(value -> value == null || !value.matches("(?s).*[$\\r\\n].*"));
    }

    public Map<String, String> toEnv() {
        Map<String, String> env = new LinkedHashMap<>();
        if (!isEnabled()) {
            return env;
        }
        env.put(SecretEnv.SMTP_HOST.name(), host);
        env.put(SecretEnv.SMTP_PORT.name(), String.valueOf(port));
        env.put(SecretEnv.SMTP_FROM.name(), from);
        env.put(SecretEnv.SMTP_AUTH.name(), String.valueOf(isAuth()));
        env.put(SecretEnv.SMTP_USER.name(), isAuth() ? user : "");
        env.put(SecretEnv.SMTP_PASSWORD.name(), isAuth() ? password : "");
        env.put(SecretEnv.SMTP_STARTTLS.name(), String.valueOf(tls == SmtpTls.STARTTLS));
        env.put(SecretEnv.SMTP_SSL.name(), String.valueOf(tls == SmtpTls.SSL));
        return env;
    }

    public void fromEnv(Map<String, String> env) {
        host = blankToNull(env.get(SecretEnv.SMTP_HOST.name()));
        if ("true".equals(env.get(SecretEnv.SMTP_SSL.name()))) {
            tls = SmtpTls.SSL;
        } else if ("false".equals(env.get(SecretEnv.SMTP_STARTTLS.name()))) {
            tls = SmtpTls.NONE;
        } else {
            tls = SmtpTls.STARTTLS;
        }
        port = BaseFLNetDeployableInstance.intOr(env.get(SecretEnv.SMTP_PORT.name()), tls.getDefaultPort());
        from = blankToNull(env.get(SecretEnv.SMTP_FROM.name()));
        user = blankToNull(env.get(SecretEnv.SMTP_USER.name()));
        password = blankToNull(env.get(SecretEnv.SMTP_PASSWORD.name()));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}

package bio.cosy.flnet.cli.base.deployment;

import bio.cosy.flnet.cli.base.env.CommonSecretEnv;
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
        env.put(CommonSecretEnv.SMTP_HOST.key(), host);
        env.put(CommonSecretEnv.SMTP_PORT.key(), String.valueOf(port));
        env.put(CommonSecretEnv.SMTP_FROM.key(), from);
        env.put(CommonSecretEnv.SMTP_AUTH.key(), String.valueOf(isAuth()));
        env.put(CommonSecretEnv.SMTP_USER.key(), isAuth() ? user : "");
        env.put(CommonSecretEnv.SMTP_PASSWORD.key(), isAuth() ? password : "");
        env.put(CommonSecretEnv.SMTP_STARTTLS.key(), String.valueOf(tls == SmtpTls.STARTTLS));
        env.put(CommonSecretEnv.SMTP_SSL.key(), String.valueOf(tls == SmtpTls.SSL));
        return env;
    }

    public void fromEnv(Map<String, String> env) {
        host = blankToNull(CommonSecretEnv.SMTP_HOST.in(env));
        if ("true".equals(CommonSecretEnv.SMTP_SSL.in(env))) {
            tls = SmtpTls.SSL;
        } else if ("false".equals(CommonSecretEnv.SMTP_STARTTLS.in(env))) {
            tls = SmtpTls.NONE;
        } else {
            tls = SmtpTls.STARTTLS;
        }
        port = BaseFLNetDeployableInstance.intOr(CommonSecretEnv.SMTP_PORT.in(env), tls.getDefaultPort());
        from = blankToNull(CommonSecretEnv.SMTP_FROM.in(env));
        user = blankToNull(CommonSecretEnv.SMTP_USER.in(env));
        password = blankToNull(CommonSecretEnv.SMTP_PASSWORD.in(env));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}

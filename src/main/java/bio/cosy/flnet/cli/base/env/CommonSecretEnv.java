package bio.cosy.flnet.cli.base.env;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

@Getter
@RequiredArgsConstructor
@Accessors(fluent = true)
public enum CommonSecretEnv implements EnvVariable {
    POSTGRES_PASSWORD("Password of the database in the secret file's service"),
    QUARKUS_DATASOURCE_PASSWORD("Password of the database in the secret file's service (Quarkus datasource)"),
    KC_BOOTSTRAP_ADMIN_USERNAME("Bootstrap admin username of the deployment's Keycloak"),
    KC_BOOTSTRAP_ADMIN_PASSWORD("Bootstrap admin password of the deployment's Keycloak"),
    KC_DB_PASSWORD("Password of the deployment's Keycloak database"),
    SMTP_HOST("SMTP server Keycloak sends mails with (read when the realm is imported, empty: no mails)"),
    SMTP_PORT("Port of the SMTP server"),
    SMTP_FROM("Sender address of Keycloak mails"),
    SMTP_AUTH("Whether Keycloak logs in to the SMTP server"),
    SMTP_USER("SMTP login"),
    SMTP_PASSWORD("SMTP password"),
    SMTP_STARTTLS("Use STARTTLS for SMTP"),
    SMTP_SSL("Use SSL/TLS for SMTP (port 465)");

    private final String description;
}

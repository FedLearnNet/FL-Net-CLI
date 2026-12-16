package bio.cosy.flnet.cli.base.deployment;

import bio.cosy.flnet.cli.base.env.SecretEnv;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/**
 * Secrets flnet generates, with the secret file and key they are read back from.
 */
@Getter
@RequiredArgsConstructor
@Accessors(fluent = true)
public enum GeneratedSecret {
    ORCH_DB_PASSWORD(BaseFLNetDeployableInstance.ORCH_SECRETS, SecretEnv.POSTGRES_PASSWORD, false, false),
    KEYCLOAK_DB_PASSWORD(BaseFLNetDeployableInstance.KEYCLOAK_SECRETS, SecretEnv.KC_DB_PASSWORD, false, false),
    // typed by the admin on first login, so shorter
    KEYCLOAK_ADMIN_PASSWORD(BaseFLNetDeployableInstance.KEYCLOAK_SECRETS, SecretEnv.KC_BOOTSTRAP_ADMIN_PASSWORD, true, false),
    LEARNING_DB_PASSWORD(FLNetClientDeployment.LEARNING_SECRETS, SecretEnv.POSTGRES_PASSWORD, false, false),
    LEARNING_CLIENT_SECRET(FLNetClientDeployment.LEARNING_SECRETS, SecretEnv.QUARKUS_OIDC_CREDENTIALS_SECRET, false, false),
    NEO4J_PASSWORD(FLNetPlatformDeployment.DATAMODELER_SECRETS, SecretEnv.QUARKUS_NEO4J_AUTHENTICATION_PASSWORD, false, false),
    DATAMODELER_CLIENT_SECRET(FLNetPlatformDeployment.DATAMODELER_SECRETS, SecretEnv.QUARKUS_OIDC_CREDENTIALS_SECRET, false, false),
    GLOBAL_LEARNING_CLIENT_SECRET(FLNetPlatformDeployment.GLOBAL_LEARNING_SECRETS, SecretEnv.QUARKUS_OIDC_CREDENTIALS_SECRET, false, false),
    GLOBAL_LEARNING_DB_PASSWORD(FLNetPlatformDeployment.GLOBAL_LEARNING_SECRETS, SecretEnv.POSTGRES_PASSWORD, false, false),
    // came after the others, so existing platforms get it on their next init
    REGISTRY_PUSH_PASSWORD(BaseFLNetDeployableInstance.ORCH_SECRETS, SecretEnv.PIPELINE_DOCKER_PASSWORD, false, true);

    private final String file;
    private final SecretEnv key;
    private final boolean adminPassword;
    private final boolean addedLater;
}

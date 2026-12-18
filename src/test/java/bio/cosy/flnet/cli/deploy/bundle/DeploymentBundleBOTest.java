package bio.cosy.flnet.cli.deploy.bundle;

import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.system.FileBO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeploymentBundleBOTest {

    private final DeploymentBundleBO bo = new DeploymentBundleBO();

    @BeforeEach
    void setUp() {
        bo.fileBO = new FileBO();
    }

    @Test
    void neverShipsSecretsOrLocalData() {
        assertFalse(DeploymentBundleBO.isDeploymentFile(".env"));
        assertFalse(DeploymentBundleBO.isDeploymentFile("env/orch-secrets.env"));
        assertFalse(DeploymentBundleBO.isDeploymentFile(".flnet/migrations.json"));
        assertFalse(DeploymentBundleBO.isDeploymentFile(".flnet/backups/transaction/env/orch-secrets.env"));
        assertFalse(DeploymentBundleBO.isDeploymentFile("self_signed_certs/privkey.pem"));
        assertFalse(DeploymentBundleBO.isDeploymentFile("self_signed_certs/san.cnf"));
        assertFalse(DeploymentBundleBO.isDeploymentFile("umls/MRCONSO.RRF"));
        assertTrue(DeploymentBundleBO.isDeploymentFile("umls/.gitignore"));
        assertTrue(DeploymentBundleBO.isDeploymentFile("self_signed_certs/san.cnf.template"));
        assertTrue(DeploymentBundleBO.isDeploymentFile("docker-compose.yml"));
    }

    @Test
    void embeddedBundlesContainComposeFileAndNoSecrets() throws IOException {
        for (DeploymentKind kind : DeploymentKind.values()) {
            List<String> files = bo.files(kind, null);
            assertTrue(files.contains("docker-compose.yml"), kind + ": " + files);
            assertTrue(files.contains("nginx.conf"), kind + ": " + files);
            assertTrue(files.stream().allMatch(DeploymentBundleBO::isDeploymentFile), kind + ": " + files);
        }
    }

    @Test
    void keepsExistingFilesUnlessOverwriting(@TempDir Path dir) throws IOException {
        bo.install(DeploymentKind.CLIENT, dir, null, false);
        Path compose = dir.resolve("docker-compose.yml");
        Files.writeString(compose, "# local change");

        InstallResult kept = bo.install(DeploymentKind.CLIENT, dir, null, false);
        assertTrue(kept.getKept().contains("docker-compose.yml"));
        assertEquals("# local change", Files.readString(compose));

        bo.install(DeploymentKind.CLIENT, dir, null, true);
        assertTrue(Files.readString(compose).contains("services"));
        assertTrue(Files.isExecutable(dir.resolve("create-backup.sh")));
    }

    @Test
    void realmExportsReadSmtpFromTheKeycloakEnvAndKeepRegistrationOff(@TempDir Path dir) throws IOException {
        ObjectMapper json = new JsonMapper();
        for (DeploymentKind kind : DeploymentKind.values()) {
            Path target = dir.resolve(kind.bundle());
            bo.install(kind, target, null, false);
            JsonNode realm = json.readTree(Files.readString(target.resolve("keycloak-realms/realm-export.json")));
            JsonNode smtp = realm.path("smtpServer");
            assertEquals("${SMTP_HOST:}", smtp.path("host").asString(), kind.bundle());
            // Keycloak refuses to import an empty sender, also while SMTP is off
            assertEquals("${SMTP_FROM:noreply@localhost}", smtp.path("from").asString(), kind.bundle());
            assertEquals("${SMTP_PASSWORD:}", smtp.path("password").asString(), kind.bundle());
            assertFalse(realm.path("registrationAllowed").asBoolean(true), kind.bundle());
            assertTrue(realm.path("resetPasswordAllowed").asBoolean(false), kind.bundle());
        }
    }
}

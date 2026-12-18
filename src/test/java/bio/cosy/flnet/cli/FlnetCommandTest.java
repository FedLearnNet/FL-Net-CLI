package bio.cosy.flnet.cli;

import bio.cosy.flnet.cli.system.FileBO;
import bio.cosy.flnet.cli.system.ProcessBO;
import io.quarkus.test.junit.main.Launch;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusMainTest
class FlnetCommandTest {

    private static final FileBO FILE_BO = new FileBO();
    private static final ProcessBO PROCESS_BO = new ProcessBO();

    @TempDir
    Path home;

    @BeforeEach
    void isolateHome() {
        System.setProperty("flnet.home", home.toString());
    }

    @AfterEach
    void resetHome() {
        System.clearProperty("flnet.home");
    }

    @Test
    @Launch({"--help"})
    void printsHelp(LaunchResult result) {
        assertTrue(result.getOutput().contains("flnet client init"));
    }

    @Test
    @Launch(value = {"client"}, exitCode = 2)
    void requiresSubcommand(LaunchResult result) {
        assertTrue(result.getErrorOutput().contains("Missing required subcommand"));
    }

    @Test
    void createsEveryToolType(QuarkusMainLauncher launcher, @TempDir Path dir) throws IOException {
        for (String type : List.of("analysis", "pre-processing", "post-processing", "evaluation", "self-learned",
                "data-transformation", "extractor", "export")) {
            Path target = dir.resolve(type);
            LaunchResult result = launcher.launch("tool", "create", "My " + type + " Tool", "--type", type, "--no-input",
                    "-o", target.toString());
            assertEquals(0, result.exitCode(), result.getErrorOutput());
            String app = Files.readString(target.resolve("app.py"));
            // main.py must import exactly the class app.py defines
            var imported = java.util.regex.Pattern.compile("from app import (\\w+)").matcher(Files.readString(target.resolve("main.py")));
            assertTrue(imported.find());
            assertTrue(app.contains("class " + imported.group(1) + "("), app);
            assertTrue(Files.readString(target.resolve("app.yml")).contains("type: " + type.toUpperCase().replace('-', '_')));
            assertEquals(!type.equals("data-transformation"), Files.exists(target.resolve("config.py")));
            assertTrue(Files.exists(target.resolve(".gitignore")));
            assertFalse(app.contains("{tool."), "unrendered template expression in " + type);
        }
    }

    @Test
    void createsFederatedToolAndRefusesNonEmptyTarget(QuarkusMainLauncher launcher, @TempDir Path dir) throws IOException {
        Path target = dir.resolve("fed");
        LaunchResult result = launcher.launch("tool", "create", "Fed Mean", "--federated", "--app-id", "42", "--no-input",
                "-o", target.toString());
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertTrue(Files.readString(target.resolve("main.py")).contains("engine.register_federated(FedMean())"));
        assertTrue(Files.exists(target.resolve("aggregator.py")));
        assertTrue(Files.readString(target.resolve(".env")).contains("APP_ID=42"));

        LaunchResult again = launcher.launch("tool", "create", "Fed Mean", "--no-input", "-o", target.toString());
        assertEquals(2, again.exitCode());
        assertTrue(again.getErrorOutput().contains("--force"));

        LaunchResult wrongType = launcher.launch("tool", "create", "x", "--type", "export", "--federated", "--no-input",
                "-o", dir.resolve("x").toString());
        assertEquals(2, wrongType.exitCode());
    }

    @Test
    void initializesPlatformAndKeepsSecretsOnRerun(QuarkusMainLauncher launcher, @TempDir Path dir) throws IOException {
        Path target = dir.resolve("platform");
        Path cert = Files.writeString(dir.resolve("fullchain.pem"), "cert");
        Path key = Files.writeString(dir.resolve("privkey.pem"), "key");

        LaunchResult missingCert = launcher.launch("platform", "init", "--no-input", "--dir", target.toString());
        assertEquals(2, missingCert.exitCode());
        assertTrue(missingCert.getErrorOutput().contains("--ssl-cert"));
        assertFalse(Files.exists(target.resolve(".env")), "nothing may be written before all answers are known");

        String[] args = {"platform", "init", "--no-input", "--dir", target.toString(), "--domain", "https://fl.example.org",
                "--bind-ip", "0.0.0.0", "--ssl-cert", cert.toString(), "--ssl-key", key.toString(),
                "--image-tag", "test-tag", "--frontend-image", "example/platform:custom"};
        assertEquals(0, launcher.launch(args).exitCode());
        Map<String, String> env = FILE_BO.readEnv(target.resolve(".env"));
        assertEquals("https://fl.example.org", env.get("DEPLOYED_ON_DOMAIN"));
        assertEquals("0.0.0.0:8250", env.get("NGINX_PORT"));
        assertEquals("ssl", env.get("COMPOSE_PROFILES"));
        assertEquals("test-tag", env.get("IMAGE_TAG"));
        assertEquals("example/platform:custom", env.get("FRONTEND_IMAGE"));
        String relayPort = env.get("EXPOSED_RELAY_TCP_PORT").substring(env.get("EXPOSED_RELAY_TCP_PORT").lastIndexOf(':') + 1);
        assertEquals("fl.example.org:" + relayPort, env.get("PLATFORM_RELAY_ADDRESS"));
        String flowerPort = env.get("EXPOSED_RELAY_FLOWER_PORT").substring(env.get("EXPOSED_RELAY_FLOWER_PORT").lastIndexOf(':') + 1);
        assertEquals("fl.example.org:" + flowerPort, env.get("FLOWER_RELAY_ADDRESS"));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(target.resolve(".env"))));

        Map<String, String> keycloak = FILE_BO.readEnv(target.resolve("env/keycloak-secrets.env"));
        Map<String, String> learning = FILE_BO.readEnv(target.resolve("env/global-learning-secrets.env"));
        assertEquals(learning.get("QUARKUS_OIDC_CREDENTIALS_SECRET"), keycloak.get("DATABASE_API_SECRET"));
        assertEquals(64, learning.get("POSTGRES_PASSWORD").length());

        assertEquals(0, launcher.launch(args).exitCode());
        assertEquals(keycloak, FILE_BO.readEnv(target.resolve("env/keycloak-secrets.env")));
    }

    @Test
    void configuresSmtpWithDefaultsKeepsItOnRerunAndRemovesIt(QuarkusMainLauncher launcher, @TempDir Path dir) throws IOException {
        Path target = dir.resolve("platform");
        Path cert = Files.writeString(dir.resolve("fullchain.pem"), "cert");
        Path key = Files.writeString(dir.resolve("privkey.pem"), "key");
        String[] base = {"platform", "init", "--no-input", "--dir", target.toString(), "--domain", "https://fl.example.org",
                "--bind-ip", "0.0.0.0", "--ssl-cert", cert.toString(), "--ssl-key", key.toString()};
        Path secrets = target.resolve("env/keycloak-secrets.env");

        // the password can only be typed or come from $FLNET_SMTP_PASSWORD
        String[] withLogin = java.util.stream.Stream.concat(java.util.Arrays.stream(base),
                java.util.stream.Stream.of("--smtp-host", "smtp.example.org")).toArray(String[]::new);
        LaunchResult missingPassword = launcher.launch(withLogin);
        assertEquals(2, missingPassword.exitCode());
        assertTrue(missingPassword.getErrorOutput().contains("FLNET_SMTP_PASSWORD"), missingPassword.getErrorOutput());

        String[] withSmtp = java.util.stream.Stream.concat(java.util.Arrays.stream(base),
                java.util.stream.Stream.of("--smtp-host", "smtp.example.org", "--smtp-user", "-")).toArray(String[]::new);
        LaunchResult configured = launcher.launch(withSmtp);
        assertEquals(0, configured.exitCode(), configured.getErrorOutput());
        Map<String, String> keycloak = FILE_BO.readEnv(secrets);
        assertEquals("smtp.example.org", keycloak.get("SMTP_HOST"));
        assertEquals("587", keycloak.get("SMTP_PORT"));
        assertEquals("true", keycloak.get("SMTP_STARTTLS"));
        assertEquals("noreply@fl.example.org", keycloak.get("SMTP_FROM"));
        assertEquals("false", keycloak.get("SMTP_AUTH"));
        assertEquals("", keycloak.get("SMTP_PASSWORD"));

        assertEquals(0, launcher.launch(base).exitCode());
        assertEquals(keycloak, FILE_BO.readEnv(secrets));

        String[] withoutSmtp = java.util.stream.Stream.concat(java.util.Arrays.stream(base), java.util.stream.Stream.of("--no-smtp"))
                .toArray(String[]::new);
        assertEquals(0, launcher.launch(withoutSmtp).exitCode());
        assertTrue(FILE_BO.readEnv(secrets).keySet().stream().noneMatch(name -> name.startsWith("SMTP_")));
    }

    @Test
    void initializesAndReconfiguresClient(QuarkusMainLauncher launcher, @TempDir Path dir) throws IOException {
        Path target = dir.resolve("client");
        Path password = Files.writeString(dir.resolve("password"), "s3cret\n");

        LaunchResult result = launcher.launch("client", "init", "--no-input", "--dir", target.toString(),
                "--network", "flnet", "--platform-username", "alice", "--platform-password-file", password.toString(),
                "--domain", "https://flnet.hospital.org", "--listen", "localhost", "--port", "8250", "--image-tag", "test-tag");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        Map<String, String> env = FILE_BO.readEnv(target.resolve(".env"));
        assertEquals("federated-learning.net", env.get("GLOBAL_DOMAIN"));
        assertEquals("9152", env.get("GLOBAL_TCP_PORT"));
        assertEquals("ghcr.io/fedlearnnet/frontends/local-fl-net:test-tag", env.get("FRONTEND_IMAGE"));
        assertEquals("test-tag", env.get("IMAGE_TAG"));
        assertEquals("https://flnet.hospital.org", env.get("DEPLOYED_ON_ADDRESS"));
        assertEquals("true", env.get("DISABLE_AUTOMATIC_COHORT_PERMISSION_LEARNING"));
        assertTrue(Files.readString(target.resolve("nginx.conf")).contains("server_name flnet.hospital.org;"));
        Map<String, String> secrets = FILE_BO.readEnv(target.resolve("env/local-learning-secrets.env"));
        assertEquals("alice", secrets.get("FLNET_GLOBAL_AUTH_USERNAME"));
        assertEquals("s3cret", secrets.get("FLNET_GLOBAL_AUTH_PASSWORD"));

        // reconfigure: previous answers are defaults, secrets and the platform login are kept
        LaunchResult reconfigure = launcher.launch("client", "init", "--no-input", "--dir", target.toString(), "--port", "9000",
                "--frontend-image", "example/client:custom");
        assertEquals(0, reconfigure.exitCode(), reconfigure.getErrorOutput());
        assertEquals(secrets, FILE_BO.readEnv(target.resolve("env/local-learning-secrets.env")));
        Map<String, String> reconfigured = FILE_BO.readEnv(target.resolve(".env"));
        assertEquals("9000", reconfigured.get("EXPOSED_PORT"));
        assertEquals("example/client:custom", reconfigured.get("FRONTEND_IMAGE"));
        assertEquals("https://flnet.hospital.org", reconfigured.get("DEPLOYED_ON_ADDRESS"));

        // a clean start destroys data and needs an explicit confirmation
        LaunchResult clean = launcher.launch("client", "init", "--no-input", "--dir", target.toString(), "--mode", "clean");
        assertEquals(2, clean.exitCode());
        assertEquals(secrets, FILE_BO.readEnv(target.resolve("env/local-learning-secrets.env")));
    }

    @Test
    void createsSelfSignedCertificateDuringInit(QuarkusMainLauncher launcher, @TempDir Path dir) throws IOException {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                PROCESS_BO.probe("openssl", "version").isPresent(), "openssl required");
        Path target = dir.resolve("client");
        String password = Files.writeString(dir.resolve("password"), "s3cret\n").toString();
        LaunchResult result = launcher.launch("client", "init", "--no-input", "--dir", target.toString(), "--network", "daibetes",
                "--platform-username", "alice", "--platform-password-file", password,
                "--domain", "https://flnet.internal", "--ssl", "self-signed", "--ip", "10.0.0.5", "--days", "30");
        assertEquals(0, result.exitCode(), result.getErrorOutput());
        assertTrue(Files.exists(target.resolve("self_signed_certs/fullchain.pem")));
        String san = Files.readString(target.resolve("self_signed_certs/san.cnf"));
        assertTrue(san.contains("DNS.1 = flnet.internal") && san.contains("IP.1  = 10.0.0.5"), san);
        assertFalse(result.getOutput().contains("flnet client certs"), "the certificate exists, so no manual step is left");

        Path later = dir.resolve("later");
        LaunchResult skipped = launcher.launch("client", "init", "--no-input", "--dir", later.toString(), "--name", "later", "--network", "daibetes",
                "--platform-username", "alice", "--platform-password-file", password,
                "--domain", "https://flnet.internal", "--ssl", "self-signed", "--no-create-certificate");
        assertEquals(0, skipped.exitCode(), skipped.getErrorOutput());
        assertFalse(Files.exists(later.resolve("self_signed_certs/fullchain.pem")));
        assertTrue(skipped.getOutput().contains("flnet client certs"), skipped.getOutput());
    }

    @Test
    @Launch({"client", "init", "--help"})
    void initOffersCertificateOptions(LaunchResult result) {
        assertTrue(result.getOutput().contains("[no-]create-certificate") && result.getOutput().contains("--dns"), result.getOutput());
        assertTrue(result.getOutput().contains("--no-interactive"), result.getOutput());
    }

    @Test
    void everyCommandHasHelp(QuarkusMainLauncher launcher) {
        for (String command : List.of("client", "client init", "client certs", "client up", "client down", "client status",
                "client logs", "client compose", "platform", "platform init", "platform compose", "tool", "tool create", "doctor")) {
            List<String> args = new java.util.ArrayList<>(List.of(command.split(" ")));
            args.add("--help");
            LaunchResult result = launcher.launch(args.toArray(String[]::new));
            assertEquals(0, result.exitCode(), command + ": " + result.getErrorOutput());
            assertFalse(result.getOutput().contains("null references"), command);
        }
    }

    @Test
    void generatesStandaloneComposeFile(QuarkusMainLauncher launcher, @TempDir Path dir) throws IOException {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                PROCESS_BO.probe("docker", "compose", "version").isPresent(), "docker compose CLI required");
        Path target = dir.resolve("client");
        Path generated = target.resolve("docker-compose.generated.yml");

        // --compose on init writes <dir>/docker-compose.generated.yml with the secrets inlined, owner-only
        String password = Files.writeString(dir.resolve("password"), "s3cret\n").toString();
        LaunchResult init = launcher.launch("client", "init", "--no-input", "--dir", target.toString(), "--network", "daibetes",
                "--platform-username", "alice", "--platform-password-file", password, "--compose");
        assertEquals(0, init.exitCode(), init.getErrorOutput());
        String resolved = Files.readString(generated);
        assertTrue(resolved.contains("name: fl-net-client"), resolved);
        String dbPassword = FILE_BO.readEnv(target.resolve("env/orch-secrets.env")).get("POSTGRES_PASSWORD");
        assertTrue(resolved.contains(dbPassword));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(generated)));

        // --keep-variables: no secrets, variables and env files stay referenced
        Path shareable = dir.resolve("shareable.yml");
        LaunchResult keep = launcher.launch("client", "compose", "--dir", target.toString(), "-o", shareable.toString(),
                "--keep-variables");
        assertEquals(0, keep.exitCode(), keep.getErrorOutput());
        String kept = Files.readString(shareable);
        assertFalse(kept.contains(dbPassword));
        assertTrue(kept.contains("${"));
        assertTrue(kept.contains("orch-secrets.env"));
    }

    @Test
    void composeCommandsNeedAnInitializedDirectory(QuarkusMainLauncher launcher, @TempDir Path dir) {
        LaunchResult result = launcher.launch("client", "status", "--dir", dir.toString());
        assertEquals(3, result.exitCode());
        assertTrue(result.getErrorOutput().contains("flnet client init"));
    }
}

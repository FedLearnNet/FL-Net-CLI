package bio.cosy.flnet.cli;

import bio.cosy.flnet.cli.system.FileBO;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusMainTest
class InstancesTest {

    private static final FileBO FILE_BO = new FileBO();

    private static final String DEFAULT_NAME = "default-deployment";

    @TempDir
    Path home;

    private Path passwordFile;

    @BeforeEach
    void isolateHome() throws IOException {
        System.setProperty("flnet.home", home.toString());
        passwordFile = Files.writeString(home.resolve("platform-password"), "s3cret\n");
    }

    // clients always need a platform login
    private String[] clientInit(String... args) {
        List<String> all = new ArrayList<>(List.of("client", "init", "--no-input",
                "--platform-username", "alice", "--platform-password-file", passwordFile.toString()));
        all.addAll(List.of(args));
        return all.toArray(String[]::new);
    }

    @AfterEach
    void resetHome() {
        System.clearProperty("flnet.home");
    }

    @Test
    void secondClientNeedsANameAndGetsItsOwnPortAndProject(QuarkusMainLauncher launcher) throws IOException {
        assertEquals(0, launcher.launch(clientInit("--network", "daibetes")).exitCode());
        Map<String, String> first = FILE_BO.readEnv(home.resolve("clients/" + DEFAULT_NAME + "/.env"));
        assertEquals("fl-net-client", first.get("COMPOSE_PROJECT_NAME"));
        assertEquals(DEFAULT_NAME, first.get("FLNET_INSTANCE_NAME"));

        LaunchResult unnamed = launcher.launch(clientInit("--network", "daibetes"));
        assertEquals(2, unnamed.exitCode());
        assertTrue(unnamed.getOutput().contains("already has 1 FL-Net Client instance"), unnamed.getOutput());
        assertTrue(unnamed.getErrorOutput().contains("Pass --name"), unnamed.getErrorOutput());

        LaunchResult named = launcher.launch(clientInit("--network", "daibetes", "--name", "site-b"));
        assertEquals(0, named.exitCode(), named.getErrorOutput());
        Map<String, String> second = FILE_BO.readEnv(home.resolve("clients/site-b/.env"));
        assertEquals("fl-net-client-site-b", second.get("COMPOSE_PROJECT_NAME"));
        assertNotEquals(first.get("EXPOSED_PORT"), second.get("EXPOSED_PORT"));
        // container names follow the project, so both clients can run side by side
        String compose = Files.readString(home.resolve("clients/site-b/docker-compose.yml"));
        assertTrue(compose.contains("container_name: ${COMPOSE_PROJECT_NAME}-controller"), compose);
        assertTrue(named.getOutput().contains("flnet client up --name site-b"), named.getOutput());

        // an explicit port of another instance is refused, the failed instance leaves nothing behind
        LaunchResult conflict = launcher.launch(clientInit("--network", "daibetes", "--name", "site-c",
                "--port", first.get("EXPOSED_PORT")));
        assertEquals(2, conflict.exitCode());
        assertTrue(conflict.getErrorOutput().contains("already used by client '" + DEFAULT_NAME + "'"), conflict.getErrorOutput());
        assertTrue(Files.notExists(home.resolve("clients/site-c/.env")));

        // a platform next to the clients does not reuse their ports
        Path cert = Files.writeString(home.resolve("fullchain.pem"), "cert");
        LaunchResult platform = launcher.launch("platform", "init", "--no-input", "--domain", "https://fl.example.org",
                "--bind-ip", "0.0.0.0", "--ssl-cert", cert.toString(), "--ssl-key", cert.toString());
        assertEquals(0, platform.exitCode(), platform.getErrorOutput());
        String nginxPort = FILE_BO.readEnv(home.resolve("platforms/" + DEFAULT_NAME + "/.env")).get("NGINX_PORT").replace("0.0.0.0:", "");
        assertNotEquals(first.get("EXPOSED_PORT"), nginxPort);
        assertNotEquals(second.get("EXPOSED_PORT"), nginxPort);
    }

    @Test
    void selectsListsAndShowsInstances(QuarkusMainLauncher launcher) {
        assertEquals(0, launcher.launch(clientInit("--network", "daibetes")).exitCode());

        // one instance: selected automatically, info shows details directly
        LaunchResult info = launcher.launch("client", "info");
        assertEquals(0, info.exitCode());
        assertTrue(info.getOutput().contains("FL-Net Client '" + DEFAULT_NAME + "'"), info.getOutput());
        assertTrue(info.getOutput().replaceAll(" +", " ").contains("Compose project fl-net-client"), info.getOutput());

        assertEquals(0, launcher.launch(clientInit("--network", "microbaiome", "--name", "micro")).exitCode());

        // several instances: info lists them, operations need --name
        LaunchResult list = launcher.launch("client", "info");
        assertEquals(0, list.exitCode());
        assertTrue(list.getOutput().contains("default") && list.getOutput().contains("micro"), list.getOutput());
        assertTrue(list.getOutput().contains("info --name <name>"), list.getOutput());

        LaunchResult ambiguous = launcher.launch("client", "status");
        assertEquals(2, ambiguous.exitCode());
        assertTrue(ambiguous.getErrorOutput().contains(DEFAULT_NAME + ", micro"), ambiguous.getErrorOutput());

        LaunchResult unknown = launcher.launch("client", "logs", "--name", "nope");
        assertEquals(2, unknown.exitCode());
        assertTrue(unknown.getErrorOutput().contains("Existing: " + DEFAULT_NAME + ", micro"), unknown.getErrorOutput());

        LaunchResult details = launcher.launch("client", "info", "--name", "micro");
        assertTrue(details.getOutput().contains("microb-ai-net.federated-learning.net"), details.getOutput());

        LaunchResult all = launcher.launch("list");
        assertEquals(0, all.exitCode());
        assertTrue(all.getOutput().contains("client     micro"), all.getOutput());

        LaunchResult badName = launcher.launch(clientInit("--name", "Site_B"));
        assertEquals(2, badName.exitCode());
    }

    @Test
    void networksComeFromConfiguration(QuarkusMainLauncher launcher) {
        LaunchResult help = launcher.launch("client", "init", "--help");
        assertTrue(help.getOutput().replaceAll("\\s+", " ").contains("Network to join: flnet, microbaiome, daibetes,"), help.getOutput());

        assertEquals(0, launcher.launch(clientInit("--network", "microbaiome")).exitCode());
        Map<String, String> env = FILE_BO.readEnv(home.resolve("clients/" + DEFAULT_NAME + "/.env"));
        assertEquals("microb-ai-net.federated-learning.net", env.get("GLOBAL_DOMAIN"));
        assertEquals("9154", env.get("GLOBAL_TCP_PORT"));
        assertEquals("ghcr.io/fedlearnnet/frontends/local-microbaiome:latest", env.get("FRONTEND_IMAGE"));
    }
}

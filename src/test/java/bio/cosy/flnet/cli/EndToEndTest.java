package bio.cosy.flnet.cli;

import bio.cosy.flnet.cli.system.FileBO;
import bio.cosy.flnet.cli.system.ProcessBO;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Sets up a real platform and a client with the CLI and runs them through their whole life: pull, up, health, down and up
 * again (removes and recreates a box), backup and restore of the client database, migrate, upgrade prepare, apply and
 * rollback, clean. Needs docker with the compose plugin, openssl and access to the image registries (private ghcr.io
 * packages need {@code docker login ghcr.io}); takes several minutes.
 *
 * <pre>./mvnw test -Pe2e -De2e.runtime=docker|dind|kubernetes</pre>
 * <p>
 * {@code -De2e.runtime} where the deployments run (default docker): the Docker of this machine, a DinD container each, or a
 * DinD pod each in the current kubectl context (reached with kubectl port-forward).
 * {@code -De2e.timeout-minutes=<n>} how long the services may take to become healthy after each step (default 15),
 * {@code -De2e.image-tag=<tag>} the images under test (default {@value #DEFAULT_IMAGE_TAG}, i.e. the develop builds;
 * {@code latest} for main).
 */
@QuarkusMainTest
@Tag("e2e")
class EndToEndTest {

    private static final FileBO FILE_BO = new FileBO();
    private static final ProcessBO PROCESS_BO = new ProcessBO();

    /**
     * Readiness checks that cannot be UP in this setup: the client runs without federation, so its WebSocket
     * to the platform is never connected.
     */
    private static final Set<String> CLIENT_READINESS_IGNORED = Set.of("websocket-client-readiness");

    private static final String DEFAULT_IMAGE_TAG = "staging";
    private static final String DOCKER = "docker";
    private static final String DIND = "dind";
    private static final String KUBERNETES = "kubernetes";
    private static final String RUNTIME = System.getProperty("e2e.runtime", DOCKER);
    private static final String BACKUP = "e2e-backup";
    // a table that exists only after the backup, so the restore must drop it
    private static final String MARKER = "e2e_marker";

    private static final ObjectMapper JSON = new JsonMapper();

    @TempDir
    Path home;

    @TempDir
    Path certificates;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    // random so the docker compose projects never collide with a real instance or a parallel run
    private final String name = "e2e-" + HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextInt()).substring(0, 6);

    // kubernetes only: kubectl port-forward per deployment, started again when its pod is replaced
    private final Map<String, Process> forwards = new LinkedHashMap<>();
    private final Map<String, Integer> ports = new LinkedHashMap<>();

    private QuarkusMainLauncher launcher;
    private boolean passed;
    private String platformUrl;
    private String clientUrl;

    @BeforeEach
    void isolateHome() {
        System.setProperty("flnet.home", home.toString());
    }

    @Test
    void runsPlatformAndClientThroughTheirWholeLife(QuarkusMainLauncher launcher) throws Exception {
        assertTrue(Set.of(DOCKER, DIND, KUBERNETES).contains(RUNTIME), "-De2e.runtime must be docker, dind or kubernetes: " + RUNTIME);
        assumeTrue(PROCESS_BO.probe("docker", "compose", "version").isPresent(), "docker compose required");
        assumeTrue(PROCESS_BO.probe("docker", "info", "--format", "{{.ServerVersion}}").isPresent(), "running docker daemon required");
        assumeTrue(PROCESS_BO.probe("openssl", "version").isPresent(), "openssl required");
        if (KUBERNETES.equals(RUNTIME)) {
            assumeTrue(PROCESS_BO.probe("kubectl", "get", "nodes", "--output", "name").isPresent(), "kubectl with a reachable cluster required");
        }
        this.launcher = launcher;

        int platformPort = freePort();
        int relayPort = freePort();
        int clientPort = freePort();
        ports.put("platform", platformPort);
        ports.put("client", clientPort);
        Path cert = certificates.resolve("fullchain.pem");
        Path key = certificates.resolve("privkey.pem");
        assertEquals(0, PROCESS_BO.runInteractive(certificates, List.of("openssl", "req", "-x509", "-newkey", "rsa:2048",
                "-nodes", "-days", "1", "-subj", "/CN=localhost", "-addext", "subjectAltName=DNS:localhost",
                "-keyout", key.toString(), "-out", cert.toString())), "self-signed certificate for the relay");

        String imageTag = System.getProperty("e2e.image-tag", DEFAULT_IMAGE_TAG);
        // the upgrade target: the same images, so all steps run without new ones
        System.setProperty("flnet.images.tag", imageTag);
        platformUrl = "http://localhost:" + platformPort;
        clientUrl = "http://localhost:" + clientPort;

        // 1. set up
        flnet(withRuntime("platform", "init", "--no-input", "--yes", "--name", name, "--domain", platformUrl,
                "--port", String.valueOf(platformPort), "--relay-port", String.valueOf(relayPort), "--ssl-cert", cert.toString(),
                "--ssl-key", key.toString(), "--no-nginx-ssl", "--min-clients", "1", "--image-tag", imageTag));
        flnet(withRuntime("client", "init", "--no-input", "--yes", "--name", name, "--network", "custom", "--platform-url", platformUrl,
                "--platform-relay-port", String.valueOf(relayPort), "--platform-username", "e2e-client",
                "--platform-password-file", Files.writeString(home.resolve("platform-password"), "e2e\n").toString(), "--no-federation",
                "--listen", "localhost", "--port", String.valueOf(clientPort), "--image-tag", imageTag));
        Path platformDir = home.resolve("platforms").resolve(name);
        Path clientDir = home.resolve("clients").resolve(name);
        assertEquals("127.0.0.1:" + platformPort, FILE_BO.readEnv(platformDir.resolve(".env")).get("NGINX_PORT"));
        assertEquals(String.valueOf(clientPort), FILE_BO.readEnv(clientDir.resolve(".env")).get("EXPOSED_PORT"));
        assertEquals(imageTag, FILE_BO.readEnv(platformDir.resolve(".env")).get("IMAGE_TAG"));
        assertEquals(imageTag, FILE_BO.readEnv(clientDir.resolve(".env")).get("IMAGE_TAG"));

        // 2. pull (nothing runs yet, so nothing is restarted) and start; a box pulls in its daemon, which up starts
        if (DOCKER.equals(RUNTIME)) {
            flnet("platform", "pull", "--no-input", "--name", name);
            flnet("client", "pull", "--no-input", "--name", name);
        }
        flnet("platform", "up", "--no-input", "--name", name);
        flnet("client", "up", "--no-input", "--name", name);
        if (!DOCKER.equals(RUNTIME)) {
            flnet("platform", "pull", "--no-input", "--name", name);
            flnet("client", "pull", "--no-input", "--name", name);
        }

        // 3. health of both, then both show up as instances
        awaitPlatformHealthy();
        awaitClientHealthy();
        LaunchResult list = flnet("list");
        assertTrue(list.getOutput().contains(name), list.getOutput());

        // 4. down removes the containers or the box, the data stays; up creates them again
        flnet("client", "down", "--no-input", "--name", name);
        assertRemovedWithDataKept("client");
        flnet("client", "up", "--no-input", "--name", name);
        awaitClientHealthy();

        // 5. backup, change the database, restore
        flnet("client", "backup", "--no-input", "--name", name, BACKUP);
        assertTrue(hasDump(clientDir.resolve("backups"), "local-learning-db.sql"), "dump of local-learning-db in the backup");
        sql("client", "local-learning-db", "create table " + MARKER + " (id int)");
        assertEquals(MARKER, sql("client", "local-learning-db", "select to_regclass('public." + MARKER + "')"));
        flnet("client", "restore", "--no-input", "--yes", "--name", name, BACKUP);
        assertEquals("", sql("client", "local-learning-db", "select to_regclass('public." + MARKER + "')"), "restored without the marker");
        awaitClientHealthy();

        // 6. migrate: the Keycloak realm against the running services
        flnet("client", "migrate", "--no-input", "--name", name, "--from", "1.0.0", "--dry-run");
        flnet("client", "migrate", "--no-input", "--yes", "--name", name, "--from", "1.0.0");
        awaitClientHealthy();

        // 7. upgrade with an autobackup, then back to it
        flnet("upgrade", "prepare", "--dir", clientDir.toString());
        flnet("upgrade", "apply", "--yes", "--dir", clientDir.toString());
        awaitClientHealthy();
        flnet("upgrade", "rollback", "--dir", clientDir.toString());
        awaitClientHealthy();
        passed = true;
    }

    @AfterEach
    void cleanUp() {
        try {
            if (launcher != null) { // null: skipped before anything was created
                removeInstances();
            }
        } finally {
            forwards.values().forEach(Process::destroy);
            System.clearProperty("flnet.home");
            System.clearProperty("flnet.images.tag");
        }
    }

    private void removeInstances() {
        List<String> failures = new ArrayList<>();
        for (String kind : List.of("client", "platform")) {
            if (!Files.isDirectory(home.resolve(kind + "s").resolve(name))) {
                continue;
            }
            if (!passed) {
                print(launcher.launch(kind, "status", "--no-input", "--name", name));
                print(launcher.launch(kind, "logs", "--no-input", "--name", name, "--tail", "80"));
            }
            LaunchResult clean = launcher.launch(kind, "clean", "--no-input", "--yes", "--purge", "--name", name);
            if (clean.exitCode() != 0) {
                failures.add(kind + " clean: " + clean.getErrorOutput());
            }
            String project = project(kind);
            String label = "label=com.docker.compose.project=" + project;
            leftovers("containers", project, List.of("docker", "ps", "-aq", "--filter", label), failures);
            leftovers("volumes", project, List.of("docker", "volume", "ls", "-q", "--filter", label), failures);
            leftovers("networks", project, List.of("docker", "network", "ls", "-q", "--filter", label), failures);
            if (DIND.equals(RUNTIME)) {
                leftovers("DinD container", project, List.of("docker", "ps", "-aq", "--filter", "name=^" + project + "-dind$"), failures);
                leftovers("DinD volume", project, List.of("docker", "volume", "ls", "-q", "--filter", "name=^" + project + "-dind$"), failures);
            }
            if (KUBERNETES.equals(RUNTIME)) {
                leftovers("namespace", project, List.of("kubectl", "get", "namespace", project, "--ignore-not-found", "--output", "name"), failures);
            }
            if (Files.exists(home.resolve(kind + "s").resolve(name))) {
                failures.add(kind + " directory still exists after --purge");
            }
        }
        if (!failures.isEmpty()) {
            fail("Clean up incomplete:\n" + String.join("\n", failures));
        }
    }

    // Quarkus health inside the containers, the rest behind the nginx of the deployment
    private void awaitPlatformHealthy() throws InterruptedException {
        Instant deadline = deadline();
        awaitContainerHealthy("platform", "datamodeler-api", "/q/health", Set.of(), deadline);
        awaitContainerHealthy("platform", "global-learning-api", "/q/health", Set.of(), deadline);
        Map<String, Predicate<HttpResponse<String>>> checks = new LinkedHashMap<>();
        checks.put(platformUrl + "/auth/realms/FLNet-Platform", EndToEndTest::ok);
        checks.put(platformUrl + "/", EndToEndTest::ok);
        // not public: Quarkus endpoints and the data modeler (only via the global API)
        checks.put(platformUrl + "/api/q/health", EndToEndTest::notFound);
        checks.put(platformUrl + "/data-modeler/q/health", response -> response.statusCode() != 200 || !response.body().contains("\"checks\""));
        awaitHealthy("platform", checks, deadline);
    }

    private void awaitClientHealthy() throws InterruptedException {
        Instant deadline = deadline();
        awaitContainerHealthy("client", "local-learning-api", "/q/health/live", Set.of(), deadline);
        awaitContainerHealthy("client", "local-learning-api", "/q/health/ready", CLIENT_READINESS_IGNORED, deadline);
        Map<String, Predicate<HttpResponse<String>>> checks = new LinkedHashMap<>();
        checks.put(clientUrl + "/auth/realms/FLNet-Client", EndToEndTest::ok);
        checks.put(clientUrl + "/", EndToEndTest::ok);
        checks.put(clientUrl + "/local-learning-api/q/health", EndToEndTest::notFound);
        awaitHealthy("client", checks, deadline);
    }

    private void awaitHealthy(String kind, Map<String, Predicate<HttpResponse<String>>> checks, Instant deadline) throws InterruptedException {
        for (var check : checks.entrySet()) {
            awaitHealthy(kind, check.getKey(), check.getValue(), deadline);
        }
    }

    private void awaitHealthy(String kind, String url, Predicate<HttpResponse<String>> healthy, Instant deadline) throws InterruptedException {
        String last = "no response";
        while (Instant.now().isBefore(deadline)) {
            forward(kind);
            try {
                HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).build(),
                        HttpResponse.BodyHandlers.ofString());
                if (healthy.test(response)) {
                    return;
                }
                last = response.statusCode() + " " + response.body();
            } catch (IOException e) {
                last = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            Thread.sleep(5_000);
        }
        fail(url + " did not become healthy in time. Last response: " + last);
    }

    private void awaitContainerHealthy(String kind, String service, String path, Set<String> ignored, Instant deadline)
            throws InterruptedException {
        String last = "no response";
        while (Instant.now().isBefore(deadline)) {
            String container = container(kind, service);
            if (!container.isEmpty()) {
                // without -f: a 503 still has the checks in the body
                last = attempt(boxed(kind, List.of("docker", "exec", container, "curl", "-sS", "--max-time", "10", "http://localhost:8080" + path)));
                if (healthy(last, ignored)) {
                    return;
                }
            }
            Thread.sleep(5_000);
        }
        fail(project(kind) + "/" + service + " " + path + " did not become healthy in time. Last response: " + last);
    }

    // a pod listening on localhost only has a ClusterIP service, reached through kubectl
    private void forward(String kind) {
        if (!KUBERNETES.equals(RUNTIME) || forwards.containsKey(kind) && forwards.get(kind).isAlive()) {
            return;
        }
        String project = project(kind);
        int port = ports.get(kind);
        try {
            forwards.put(kind, new ProcessBuilder("kubectl", "--namespace", project, "port-forward", "service/" + project, port + ":" + port)
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start());
            Thread.sleep(1_000);
        } catch (IOException e) {
            fail("kubectl port-forward for " + project + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void assertRemovedWithDataKept(String kind) {
        String project = project(kind);
        if (DIND.equals(RUNTIME)) {
            assertEquals("", output(List.of("docker", "ps", "-aq", "--filter", "name=^" + project + "-dind$"), ""), "DinD container removed");
            assertFalse(output(List.of("docker", "volume", "ls", "-q", "--filter", "name=^" + project + "-dind$"), "").isEmpty(),
                    "DinD volume kept");
        } else if (KUBERNETES.equals(RUNTIME)) {
            assertEquals("", output(List.of("kubectl", "--namespace", project, "get", "statefulset", project, "--ignore-not-found",
                    "--output", "name"), ""), "StatefulSet removed");
            assertFalse(output(List.of("kubectl", "--namespace", project, "get", "pvc", "--output", "name"), "").isEmpty(), "volume kept");
        } else {
            String label = "label=com.docker.compose.project=" + project;
            assertEquals("", output(List.of("docker", "ps", "-aq", "--filter", label), ""), "containers removed");
            assertFalse(output(List.of("docker", "volume", "ls", "-q", "--filter", label), "").isEmpty(), "volumes kept");
        }
    }

    // the single value of a query in the database of a postgres service
    private String sql(String kind, String service, String query) {
        String container = container(kind, service);
        assertFalse(container.isEmpty(), service + " runs");
        List<String> psql = List.of("docker", "exec", container, "sh", "-c", "psql -U \"$POSTGRES_USER\" -d \"$POSTGRES_DB\" -tAc \"$0\"", query);
        try {
            Process process = new ProcessBuilder(boxed(kind, psql)).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            assertEquals(0, process.waitFor(), query + ": " + output);
            return output;
        } catch (IOException e) {
            return fail(query + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return fail(query + ": interrupted");
        }
    }

    private String container(String kind, String service) {
        return output(boxed(kind, List.of("docker", "ps", "-q", "--filter", "label=com.docker.compose.project=" + project(kind),
                "--filter", "label=com.docker.compose.service=" + service)), "");
    }

    // the command for the Docker that runs the deployment
    private List<String> boxed(String kind, List<String> command) {
        String project = project(kind);
        List<String> boxed = new ArrayList<>();
        if (DIND.equals(RUNTIME)) {
            boxed.addAll(List.of("docker", "exec", project + "-dind"));
        } else if (KUBERNETES.equals(RUNTIME)) {
            boxed.addAll(List.of("kubectl", "--namespace", project, "exec", project + "-0", "--container", "docker", "--"));
        }
        boxed.addAll(command);
        return boxed;
    }

    private String[] withRuntime(String... args) {
        if (DOCKER.equals(RUNTIME)) {
            return args;
        }
        return Stream.concat(Stream.of(args), Stream.of("--" + RUNTIME)).toArray(String[]::new);
    }

    private String project(String kind) {
        return "fl-net-" + kind + "-" + name;
    }

    private LaunchResult flnet(String... args) {
        LaunchResult result = launcher.launch(args);
        assertEquals(0, result.exitCode(), "flnet " + String.join(" ", args) + "\n" + result.getOutput() + "\n" + result.getErrorOutput());
        return result;
    }

    // the output, or why there is none
    private static String attempt(List<String> command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return "timed out: " + String.join(" ", command);
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            return process.exitValue() == 0 ? output : "exit " + process.exitValue() + ": " + output;
        } catch (IOException e) {
            return e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "interrupted";
        }
    }

    private static void print(LaunchResult result) {
        System.out.println(result.getOutput());
        System.out.println(result.getErrorOutput());
    }

    private static Instant deadline() {
        return Instant.now().plus(Duration.ofMinutes(Long.getLong("e2e.timeout-minutes", 15)));
    }

    private static boolean hasDump(Path backups, String file) throws IOException {
        try (Stream<Path> paths = Files.walk(backups)) {
            return paths.anyMatch(path -> path.endsWith(file) && path.toFile().length() > 0);
        }
    }

    private static String output(List<String> command, String fallback) {
        return PROCESS_BO.output(command.toArray(String[]::new)).orElse(fallback).strip();
    }

    private static boolean ok(HttpResponse<String> response) {
        return response.statusCode() == 200;
    }

    private static boolean notFound(HttpResponse<String> response) {
        return response.statusCode() == 404;
    }

    /**
     * A MicroProfile health response is healthy if every check (except the ignored ones) is UP. The overall
     * status is not used, so that an ignored check that is DOWN does not fail it.
     */
    private static boolean healthy(String body, Set<String> ignored) {
        try {
            JsonNode checks = JSON.readTree(body).path("checks");
            if (!checks.isArray() || checks.isEmpty()) {
                return false;
            }
            for (JsonNode check : checks) {
                if (!ignored.contains(check.path("name").asString()) && !"UP".equals(check.path("status").asString())) {
                    return false;
                }
            }
            return true;
        } catch (JacksonException e) {
            return false; // e.g. an error message while the service starts
        }
    }

    private static void leftovers(String what, String project, List<String> command, List<String> failures) {
        String ids = output(command, "");
        if (!ids.isEmpty()) {
            failures.add(what + " of " + project + " left: " + ids.replace('\n', ' '));
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }
}

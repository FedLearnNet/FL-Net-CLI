package bio.cosy.flnet.cli.deploy.runtime.kubernetes;

import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.base.deployment.FLNetClientDeployment;
import bio.cosy.flnet.cli.deploy.bundle.DeploymentBundleBO;
import bio.cosy.flnet.cli.deploy.bundle.InstallResult;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.WebAddress;
import bio.cosy.flnet.cli.system.FileBO;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class KubernetesBOTest {
    private static final Path BUNDLES = Path.of("src/main/resources/bundles");
    // plain text: a compose service, its keys and list items; a Kubernetes workload and the names in it
    private static final Pattern COMPOSE_SERVICE = Pattern.compile("^  ([\\w-]+):$");
    private static final Pattern COMPOSE_KEY = Pattern.compile("^    ([\\w-]+):\\s*(.*)$");
    private static final Pattern COMPOSE_ITEM = Pattern.compile("^\\s+- (\\S+)");
    private static final Pattern WORKLOAD = Pattern.compile("(?m)^kind: (Deployment|StatefulSet)$");
    private static final Pattern NAME = Pattern.compile("(?m)name: ([\\w-]+)");

    @Inject
    KubernetesBO kubernetesBO;

    @Inject
    KubernetesHelper helper;

    @Inject
    DeploymentBundleBO bundleBO;

    @Inject
    FileBO fileBO;

    @TempDir
    Path directory;

    @Test
    void variablesLikeCompose() {
        Map<String, String> env = Map.of("TAG", "staging", "EMPTY", "");

        assertEquals("image: x:staging", helper.interpolate("image: x:${TAG}", env, "f"));
        assertEquals("d|d|", helper.interpolate("${UNSET:-d}|${EMPTY:-d}|${EMPTY-d}", env, "f"));
        assertEquals("${TAG} $(TAG) $TAG", helper.interpolate("$${TAG} $(TAG) $TAG", env, "f"));
        assertEquals("${file:a.txt}", helper.interpolate("${file:a.txt}", env, "f"));
        CliException missing = assertThrows(CliException.class, () -> helper.interpolate("${UNSET}", env, "kubernetes/a.yaml"));
        assertTrue(missing.getMessage().contains("kubernetes/a.yaml uses ${UNSET}"));
    }

    @Test
    void filesBecomeBase64() throws IOException {
        Files.writeString(directory.resolve("a.txt"), "hi");
        Files.writeString(directory.resolve("e.env"), "K=v\n");

        assertEquals("a: aGk=\ndata: {\"K\": \"dg==\"}", helper.include("a: ${file:a.txt}\ndata: ${envfile:e.env}", directory, "f"));
        CliException missing = assertThrows(CliException.class, () -> helper.include("${file:}", directory, "kubernetes/b.yaml"));
        assertTrue(missing.getMessage().contains("kubernetes/b.yaml includes ''"));
    }

    // the embedded bundle with a .env of init: every variable set, the proxy of the profile only
    @Test
    void writesFinalFilesOfOneProfile() throws IOException {
        FLNetClientDeployment client = client(directory);
        bundleBO.install(DeploymentKind.CLIENT, directory, null, true);
        client.toSecretFiles().forEach((file, variables) -> fileBO.writeEnv(client.getSecretsDirectory().resolve(file), variables));
        fileBO.writeEnv(client.getEnvFile(), client.toEnv());

        assertTrue(helper.write(client, null, false).getKept().isEmpty());
        Path files = directory.resolve(KubernetesHelper.DIRECTORY);
        assertTrue(Files.isRegularFile(files.resolve("reverse-proxy-unencrypted.yaml")));
        assertFalse(Files.exists(files.resolve("reverse-proxy-encrypted.yaml")));
        assertTrue(Files.readString(files.resolve("reverse-proxy-unencrypted.yaml")).contains("type: ClusterIP"));
        try (Stream<Path> written = Files.list(files)) {
            for (Path file : written.filter(file -> file.toString().endsWith(".yaml")).toList()) {
                assertFalse(Files.readString(file).contains("${"), file + " has a variable left");
            }
        }
        assertTrue(helper.write(client, null, false).getWritten().isEmpty());
    }

    // 'up' writes from the bundle init used, upgrade from the one of the CLI
    @Test
    void updateKeepsTheBundleOfInit() throws IOException {
        FLNetClientDeployment client = client(directory);
        bundleBO.install(DeploymentKind.CLIENT, directory, null, true);
        client.toSecretFiles().forEach((file, variables) -> fileBO.writeEnv(client.getSecretsDirectory().resolve(file), variables));
        fileBO.writeEnv(client.getEnvFile(), client.toEnv());
        Path bundle = directory.resolve("bundle");
        Path proxy = bundle.resolve("kubernetes/no-ssl/reverse-proxy-unencrypted.yaml");
        Files.createDirectories(proxy.getParent());
        Files.writeString(proxy, "kind: Service\n");
        Files.writeString(bundle.resolve("kubernetes/secrets.yaml"), "kind: Secret\n");
        Files.writeString(bundle.resolve("docker-compose.yml"), "services: {}\n");
        Path files = directory.resolve(KubernetesHelper.DIRECTORY);

        helper.write(client, bundle, false);
        helper.update(client);
        assertEquals("kind: Service\n", Files.readString(files.resolve("reverse-proxy-unencrypted.yaml")));
        assertFalse(Files.exists(files.resolve("orch-api.yaml")));
        helper.write(client, null, true);
        helper.update(client);
        assertTrue(Files.exists(files.resolve("orch-api.yaml")));
    }

    // edited files stay, the others follow the .env; files of an earlier bundle go unless edited
    @Test
    void keepsEditedFilesOnly() throws IOException {
        FLNetClientDeployment client = client(directory);
        bundleBO.install(DeploymentKind.CLIENT, directory, null, true);
        client.toSecretFiles().forEach((file, variables) -> fileBO.writeEnv(client.getSecretsDirectory().resolve(file), variables));
        fileBO.writeEnv(client.getEnvFile(), client.toEnv());
        helper.write(client, null, false);
        Path files = directory.resolve(KubernetesHelper.DIRECTORY);
        Files.writeString(files.resolve("orch-api.yaml"), "# edited\n", StandardOpenOption.APPEND);
        Files.writeString(files.resolve("old.yaml"), "kind: Service\n");
        Files.writeString(files.resolve(KubernetesHelper.WRITTEN), "old.yaml=" + helper.hash("kind: Service\n") + "\n",
                StandardOpenOption.APPEND);
        client.setPort(8260);
        fileBO.writeEnv(client.getEnvFile(), client.toEnv());

        InstallResult result = helper.write(client, null, false);
        assertEquals(List.of("kubernetes/orch-api.yaml"), result.getKept());
        assertTrue(result.getWritten().contains("kubernetes/reverse-proxy-unencrypted.yaml"));
        assertTrue(Files.readString(files.resolve("orch-api.yaml")).endsWith("# edited\n"));
        assertFalse(Files.exists(files.resolve("old.yaml")));
        assertTrue(helper.write(client, null, true).getKept().isEmpty());
        assertFalse(Files.readString(files.resolve("orch-api.yaml")).contains("# edited"));
    }

    @Test
    void composeCommandsBecomeKubectl() {
        FLNetClientDeployment client = client(Path.of("/srv/flnet/clients/site-a"));

        assertEquals(List.of("kubectl", "--namespace", "fl-net-client-site-a", "scale", "deployment,statefulset", "--selector",
                "app.kubernetes.io/name in (orch-api)", "--replicas=0"), kubernetesBO.stop(client, List.of("orch-api")));
        assertTrue(kubernetesBO.logs(client, "all", true, List.of()).containsAll(List.of("--selector", KubernetesBO.PART_OF, "--tail", "-1", "--follow")));
        assertEquals(List.of("kubectl", "--namespace", "fl-net-client-site-a", "scale", "deployment,statefulset", "--selector",
                "app.kubernetes.io/part-of=fl-net,app.kubernetes.io/name notin (orch-db)", "--replicas=0"),
                kubernetesBO.runOnly(client, List.of("orch-db")).getFirst());
        assertTrue(kubernetesBO.namespace(client).replaceAll("\\s", "").contains("\"kind\":\"Namespace\",\"metadata\":{\"name\":\"fl-net-client-site-a\""));
        assertEquals("ClusterIP", helper.serviceType(client));
        client.setBindIp("0.0.0.0");
        assertEquals("LoadBalancer", helper.serviceType(client));
    }

    // a service, image, environment variable or env file added to docker-compose.yml is missing in kubernetes/
    @ParameterizedTest
    @ValueSource(strings = {"client", "platform"})
    void kubernetesFilesMatchCompose(String kind) throws IOException {
        Map<String, String> workloads = workloads(BUNDLES.resolve(kind).resolve(KubernetesHelper.DIRECTORY));
        Map<String, String> images = new TreeMap<>();
        boolean services = false;
        String service = null;
        String key = null;
        for (String line : Files.readAllLines(BUNDLES.resolve(kind).resolve("docker-compose.yml"))) {
            if (!line.startsWith(" ") && !line.isBlank()) {
                services = line.equals("services:");
                service = null;
            }
            Matcher matcher;
            if (!services) {
                continue;
            } else if ((matcher = COMPOSE_SERVICE.matcher(line)).matches()) {
                service = matcher.group(1);
                assertTrue(workloads.containsKey(service), "no workload " + service);
            } else if (service != null && (matcher = COMPOSE_KEY.matcher(line)).matches()) {
                key = matcher.group(1);
                if ("image".equals(key)) {
                    images.put(service, matcher.group(2).replaceAll("\\s+#.*", ""));
                }
            } else if (service != null && (matcher = COMPOSE_ITEM.matcher(line)).matches()) {
                String item = matcher.group(1);
                Set<String> names = names(workloads.get(service));
                if ("environment".equals(key)) {
                    String variable = item.split("=", 2)[0];
                    assertTrue(names.contains(variable), service + " has no " + variable);
                } else if ("env_file".equals(key)) {
                    String secret = Path.of(item).getFileName().toString().replace(".env", "");
                    assertTrue(names.contains(secret), service + " has no secret " + secret);
                }
            }
        }
        assertEquals(images.keySet(), workloads.keySet());
        images.forEach((name, image) -> assertTrue(workloads.get(name).contains("- name: " + name + "\n          image: " + image + "\n"),
                name + " does not run " + image));
    }

    // name of each Deployment and StatefulSet -> its document
    private static Map<String, String> workloads(Path directory) throws IOException {
        Map<String, String> workloads = new TreeMap<>();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(directory)) {
            files = walk.filter(file -> file.toString().endsWith(".yaml")).toList();
        }
        for (Path file : files) {
            for (String document : Files.readString(file).split("(?m)^---$")) {
                if (WORKLOAD.matcher(document).find()) {
                    Matcher name = Pattern.compile("(?m)^  name: ([\\w-]+)$").matcher(document);
                    assertTrue(name.find(), file + " has a workload without name");
                    workloads.put(name.group(1), document);
                }
            }
        }
        return workloads;
    }

    // env variables, secrets, containers, volumes: every name: of a workload
    private static Set<String> names(String workload) {
        Set<String> names = new TreeSet<>();
        Matcher matcher = NAME.matcher(workload);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    private static FLNetClientDeployment client(Path directory) {
        FLNetClientDeployment client = new FLNetClientDeployment();
        client.setName("site-a");
        client.setDirectory(directory);
        client.setProjectName("fl-net-client-site-a");
        client.setPort(8250);
        client.setBindIp("127.0.0.1");
        client.setPlatformAddress(WebAddress.parse("https://platform.example.org"));
        return client;
    }
}

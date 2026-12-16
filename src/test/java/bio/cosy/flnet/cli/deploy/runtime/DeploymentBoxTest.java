package bio.cosy.flnet.cli.deploy.runtime;

import bio.cosy.flnet.cli.base.deployment.FLNetClientDeployment;
import bio.cosy.flnet.cli.base.deployment.SslSource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class DeploymentBoxTest {

    private static final Path DIRECTORY = Path.of("/srv/flnet/clients/site-a");

    @Inject
    DindBox dindBox;

    @Inject
    KubernetesBox kubernetesBox;

    @Inject
    ObjectMapper objectMapper;

    @Test
    void dindPublishesThePortsAndMountsFilesOutsideTheDirectory() {
        FLNetClientDeployment client = client("127.0.0.1");
        client.useSsl(SslSource.PROVIDED, Path.of("/etc/certs/site.pem"), DIRECTORY.resolve("certs/site.key"));

        List<String> args = dindBox.runArguments(client);

        assertTrue(String.join(" ", args).contains("--publish 127.0.0.1:8250:8250"), args.toString());
        assertTrue(String.join(" ", args).contains("--volume " + DIRECTORY + ":" + DIRECTORY), args.toString());
        assertTrue(args.contains("/etc/certs/site.pem:/etc/certs/site.pem:ro"), args.toString());
        // inside the deployment directory, already mounted
        assertFalse(args.stream().anyMatch(arg -> arg.contains("site.key")), args.toString());
        assertTrue(args.contains("docker:29-dind"), args.toString());
        assertEquals(DeploymentBox.hash(args), DeploymentBox.hash(dindBox.runArguments(client)));
    }

    @Test
    void composeRunsInTheProjectDirectoryOnAllInterfaces() {
        List<String> command = dindBox.compose(client("127.0.0.1"), List.of("ps"), false);

        assertEquals(List.of("docker", "exec", "--interactive", "fl-net-client-site-a-dind", "sh", "-c", "cd \"$0\" && exec env \"$@\"",
                DIRECTORY.toString(), "EXPOSED_IP_ADDRESS=0.0.0.0", "docker", "compose", "ps"), command);
    }

    @Test
    void kubernetesRunsThePodWithItsOwnVolume() {
        JsonNode manifest = objectMapper.readTree(kubernetesBox.manifest(client("127.0.0.1")));

        List<String> kinds = manifest.path("items").valueStream().map(item -> item.path("kind").asString()).toList();
        assertEquals(List.of("Namespace", "Service", "StatefulSet"), kinds);
        JsonNode service = manifest.path("items").get(1);
        assertEquals("ClusterIP", service.path("spec").path("type").asString());
        assertEquals(8250, service.path("spec").path("ports").get(0).path("targetPort").asInt());
        JsonNode statefulSet = manifest.path("items").get(2);
        assertEquals("fl-net-client-site-a", statefulSet.path("metadata").path("namespace").asString());
        JsonNode container = statefulSet.path("spec").path("template").path("spec").path("containers").get(0);
        assertTrue(container.path("securityContext").path("privileged").asBoolean());
        assertEquals(DeploymentBox.DAEMON_SCRIPT, container.path("command").get(2).asString(), "the template escapes the script");
        assertEquals("50Gi", statefulSet.path("spec").path("volumeClaimTemplates").get(0).path("spec").path("resources")
                .path("requests").path("storage").asString());
    }

    @Test
    void aPublicDeploymentGetsALoadBalancer() {
        assertEquals("LoadBalancer", kubernetesBox.serviceType(client("0.0.0.0")));
        assertEquals("ClusterIP", kubernetesBox.serviceType(client("127.0.0.1")));
    }

    @Test
    void kubernetesPointsHostPathsToTheirCopiesAndTurnsTheUpdaterOff() {
        FLNetClientDeployment client = client("0.0.0.0");
        client.useSsl(SslSource.PROVIDED, Path.of("/etc/certs/site.pem"), DIRECTORY.resolve("certs/site.key"));

        List<String> command = kubernetesBox.compose(client, List.of("up", "-d"), false);

        assertTrue(command.containsAll(List.of("FLNET_DEPLOYMENT_DIR=", "SSL_CERT_PUBLIC_KEY=/flnet/mounts/SSL_CERT_PUBLIC_KEY/site.pem",
                "SSL_CERT_PRIVATE_KEY=/flnet/files/certs/site.key")), command.toString());
        assertTrue(String.join(" ", command).contains("exec --stdin fl-net-client-site-a-0 --container docker -- sh -c"), command.toString());
        assertEquals(List.of("docker", "compose", "up", "-d"), command.subList(command.size() - 4, command.size()));
    }

    private static FLNetClientDeployment client(String listen) {
        FLNetClientDeployment client = new FLNetClientDeployment();
        client.setName("site-a");
        client.setDirectory(DIRECTORY);
        client.setProjectName("fl-net-client-site-a");
        client.setPort(8250);
        client.setBindIp(listen);
        return client;
    }
}

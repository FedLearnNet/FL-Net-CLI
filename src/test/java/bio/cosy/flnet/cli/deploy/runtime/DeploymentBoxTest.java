package bio.cosy.flnet.cli.deploy.runtime;

import bio.cosy.flnet.cli.base.deployment.FLNetClientDeployment;
import bio.cosy.flnet.cli.base.deployment.SslSource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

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
        assertTrue(args.contains("host.docker.internal:host-gateway"), args.toString());
        assertEquals("ghcr.io/fedlearnnet/fl-net-cli/dind:latest", args.getLast());
        assertEquals(DeploymentBox.hash(args), DeploymentBox.hash(dindBox.runArguments(client)));
    }

    @Test
    void composeRunsInTheProjectDirectoryOnAllInterfaces() {
        List<String> command = dindBox.compose(client("127.0.0.1"), List.of("ps"), false);

        assertEquals(List.of("docker", "exec", "--interactive", "fl-net-client-site-a-dind", "sh", "-c", "cd \"$0\" && exec env \"$@\"",
                DIRECTORY.toString(), "EXPOSED_IP_ADDRESS=0.0.0.0", "docker", "compose", "ps"), command);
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

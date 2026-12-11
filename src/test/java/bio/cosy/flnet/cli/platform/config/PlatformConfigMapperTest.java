package bio.cosy.flnet.cli.platform.config;

import bio.cosy.flnet.cli.helper.WebAddress;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

@QuarkusTest
class PlatformConfigMapperTest {

    @Inject
    PlatformConfigMapper mapper;

    @Test
    void appliesGivenOptionsOntoTheTarget() {
        PlatformConfig options = new PlatformConfig();
        options.setDomain("https://fl.example.org");
        options.setBindIp("0.0.0.0");
        options.setPort(8443);
        options.setRelayPort(9153);
        options.setFlowerPort(9301);
        options.setMinClients(5);
        options.setPlatformAggregatorEnabled(true);
        options.setSapbertEnabled(true);
        options.setSapbertDir(Path.of("/opt/sapbert"));

        PersistentPlatformConfig target = new PersistentPlatformConfig();
        mapper.updateFromOptions(options, target);

        assertEquals(WebAddress.parse("https://fl.example.org"), target.getDomain());
        assertEquals("0.0.0.0", target.getBindIp());
        assertEquals(8443, target.getNginxPort());
        assertEquals(9153, target.getRelayPort());
        assertEquals(9301, target.getFlowerPort());
        assertEquals(5, target.getMinClients());
        assertEquals(true, target.isPlatformAggregatorEnabled());
        assertEquals(true, target.isSapbertEnabled());
        assertEquals(Path.of("/opt/sapbert"), target.getSapbertDir());
    }

    @Test
    void unsetOptionsKeepTheTargetsCurrentValues() {
        PlatformConfig options = new PlatformConfig();

        PersistentPlatformConfig target = new PersistentPlatformConfig();
        target.setNginxPort(1234);
        mapper.updateFromOptions(options, target);

        assertEquals(1234, target.getNginxPort());
        assertEquals(false, target.isPlatformAggregatorEnabled());
        assertEquals(false, target.isSapbertEnabled());
    }
}

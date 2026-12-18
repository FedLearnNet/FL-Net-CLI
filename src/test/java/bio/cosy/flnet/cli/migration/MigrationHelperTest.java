package bio.cosy.flnet.cli.migration;

import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.base.deployment.FLNetClientDeployment;
import bio.cosy.flnet.cli.helper.ReleaseVersion;
import bio.cosy.flnet.cli.system.FileBO;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static bio.cosy.flnet.cli.base.TestValidator.VALIDATOR;
import static org.junit.jupiter.api.Assertions.assertEquals;

class MigrationHelperTest {

    private final MigrationCatalog catalog = new MigrationCatalog();

    MigrationHelperTest() {
        catalog.objectMapper = new JsonMapper();
        catalog.validator = VALIDATOR;
        catalog.fileBO = new FileBO();
    }

    @Test
    void selectsTheReleasesInBetweenInOrder() {
        List<MigrationStep> all = new ArrayList<>();
        all.addAll(catalog.read("1.4.0", """
                [{"type": "env", "description": "d", "remove": ["X"]}]"""));
        all.addAll(catalog.read("1.2.0", """
                [{"type": "env", "description": "a", "remove": ["X"]}]"""));
        all.addAll(catalog.read("1.3.0", """
                [{"type": "env", "description": "b", "remove": ["X"]},
                 {"type": "env", "kind": "platform", "description": "platform only", "remove": ["X"]},
                 {"type": "env", "description": "c", "remove": ["X"]}]"""));

        List<MigrationStep> selected = MigrationHelper.select(all, DeploymentKind.CLIENT, version("1.2.0"), version("1.4.0"));

        assertEquals(List.of("b", "c", "d"), selected.stream().map(MigrationStep::getDescription).toList());
        assertEquals(List.of(), MigrationHelper.select(all, DeploymentKind.CLIENT, version("1.4.0"), version("1.4.0")));
    }

    @Test
    void installedVersionComesFromTheEnvOrTheImages() {
        FLNetClientDeployment client = new FLNetClientDeployment();
        client.setImageTag("1.1.0");
        assertEquals(Optional.of(version("1.1.0")), MigrationHelper.installedVersion(client));
        client.setFlnetVersion("1.2.0");
        assertEquals(Optional.of(version("1.2.0")), MigrationHelper.installedVersion(client));
        client.setFlnetVersion(null);
        client.setImageTag("staging");
        assertEquals(Optional.empty(), MigrationHelper.installedVersion(client));
    }

    private static ReleaseVersion version(String text) {
        return ReleaseVersion.parse(text).orElseThrow();
    }
}

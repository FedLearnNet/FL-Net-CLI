package bio.cosy.flnet.cli.migration;

import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.system.FileBO;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static bio.cosy.flnet.cli.base.TestValidator.VALIDATOR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationCatalogTest {

    private final MigrationCatalog catalog = new MigrationCatalog();

    MigrationCatalogTest() {
        catalog.objectMapper = new JsonMapper();
        catalog.validator = VALIDATOR;
        catalog.fileBO = new FileBO();
    }

    @Test
    void readsTheStepsOfAFolder() {
        List<MigrationStep> steps = catalog.read("1.3.0", """
                [{"type": "env", "kind": "client", "description": "Rename A", "rename": {"A": "B"}},
                 {"type": "exec", "description": "Fix rows", "service": "orch-api-db", "command": ["psql"], "script": "fix.sql"}]""");

        assertEquals(2, steps.size());
        assertEquals("1.3.0", steps.get(0).getVersion());
        assertEquals(".env", steps.get(0).getFile());
        assertEquals(DeploymentKind.CLIENT, steps.get(0).getKind());
        assertEquals("[1.3.0] Fix rows", steps.get(1).label());
        assertEquals(List.of("in orch-api-db: psql < fix.sql"), steps.get(1).details());
    }

    @Test
    void rejectsBrokenSteps() {
        assertThrows(IllegalStateException.class, () -> catalog.read("1.3.0", """
                [{"type": "env", "description": "Typo", "renmae": {"A": "B"}}]"""));
        assertThrows(IllegalStateException.class, () -> catalog.read("1.3.0", """
                [{"type": "env", "description": "Nothing"}]"""));
        assertThrows(IllegalStateException.class, () -> catalog.read("1.3.0", """
                [{"type": "keycloak", "description": "Realm"}]"""));
        assertThrows(IllegalStateException.class, () -> catalog.read("1.3.0", """
                [{"type": "exec", "description": "No service", "command": ["true"]}]"""));
        assertThrows(IllegalStateException.class, () -> catalog.read("1.3.0", """
                [{"type": "env", "kind": "server", "description": "Unknown kind", "remove": ["X"]}]"""));
        assertThrows(IllegalStateException.class, () -> catalog.read("1.3.0.dev", "[]"));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> catalog.read("1.3.0", """
                [{"type": "exec", "description": " "}]"""));
        assertEquals("Migration 1.3.0, step ' ': description missing, exec needs service and command.", e.getMessage());
        assertEquals("Migration 1.3.0, step 'No type': type must be env or exec.", assertThrows(IllegalStateException.class,
                () -> catalog.read("1.3.0", """
                        [{"description": "No type"}]""")).getMessage());
    }

    @Test
    void theShippedMigrationsAreValid() {
        catalog.steps().forEach(step -> assertTrue(step.releaseVersion().isRelease()));
    }
}

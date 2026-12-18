package bio.cosy.flnet.cli.migration;

import bio.cosy.flnet.cli.system.FileBO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static bio.cosy.flnet.cli.base.TestValidator.VALIDATOR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationBOTest {

    private static final FileBO FILE_BO = new FileBO();

    @TempDir
    Path dir;

    private final MigrationBO bo = new MigrationBO();

    private final MigrationCatalog catalog = new MigrationCatalog();

    MigrationBOTest() {
        bo.fileBO = FILE_BO;
        catalog.objectMapper = new JsonMapper();
        catalog.validator = VALIDATOR;
        catalog.fileBO = FILE_BO;
    }

    @Test
    void changesEnvFiles() throws Exception {
        FILE_BO.writeEnv(dir.resolve(".env"), Map.of("OLD", "1", "KEPT", "user", "GONE", "x", "SET", "a"));
        List<MigrationStep> steps = catalog.read("1.3.0", """
                [{"type": "env", "description": "Settings", "rename": {"OLD": "NEW", "MISSING": "OTHER"},
                  "add": {"KEPT": "default", "ADDED": "y"}, "set": {"SET": "b"}, "remove": ["GONE"]},
                 {"type": "env", "description": "Secrets", "file": "env/orch-secrets.env", "add": {"TOKEN": "t"}},
                 {"type": "exec", "description": "Not a file step", "service": "s", "command": ["true"]}]""");

        bo.applyFiles(dir, steps);

        assertEquals(Map.of("NEW", "1", "KEPT", "user", "ADDED", "y", "SET", "b"), FILE_BO.readEnv(dir.resolve(".env")));
        assertEquals(Map.of("TOKEN", "t"), FILE_BO.readEnv(dir.resolve("env/orch-secrets.env")));
        List<MigrationStep> outside = catalog.read("1.3.0", """
                [{"type": "env", "description": "Outside", "file": "../x.env", "add": {"A": "1"}}]""");
        assertThrows(IllegalStateException.class, () -> bo.applyFiles(dir, outside));
        assertTrue(Files.notExists(dir.resolveSibling("x.env")));
    }
}

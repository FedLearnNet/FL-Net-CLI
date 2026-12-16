package bio.cosy.flnet.cli.system;

import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ProcessResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessBOTest {

    private final ProcessBO processBO = new ProcessBO();
    private final FileBO fileBO = new FileBO();

    @TempDir
    Path directory;

    private static final String JAVA = Path.of(System.getProperty("java.home"), "bin", "java").toString();

    @Test
    void preservesExitCodesInBothOutputModes() {
        List<String> command = List.of(JAVA, "--flnet-invalid-option");
        assertEquals(1, processBO.runInteractive(directory, command));
        assertEquals(1, processBO.runToFile(directory, command, directory.resolve("output")).getCode());
        assertEquals(0, processBO.runInteractive(null, List.of(JAVA, "--version")));
    }

    @Test
    void aFailureNamesTheLastErrorLine() {
        ProcessResult result = processBO.runToFile(directory, List.of(JAVA, "--flnet-invalid-option"), directory.resolve("output"));

        assertTrue(result.failed());
        assertTrue(result.getError().contains("--flnet-invalid-option"), result.getError());
        assertTrue(result.getError().strip().endsWith(result.reason()), result.reason());
    }

    @Test
    void replacesOutputWithOwnerOnlyFile() throws IOException {
        Path output = Files.writeString(directory.resolve("output"), "old contents");
        if (Files.getFileAttributeView(output, PosixFileAttributeView.class) != null) {
            Files.setPosixFilePermissions(output, PosixFilePermissions.fromString(FileBO.READABLE));
        }
        fileBO.createOwnerOnlyFile(output);
        assertEquals(0, processBO.runToFile(directory, List.of(JAVA, "--version"), output).getCode());
        assertFalse(Files.readString(output).isBlank());
        assertFalse(Files.readString(output).contains("old contents"));
        if (Files.getFileAttributeView(output, PosixFileAttributeView.class) != null) {
            assertEquals(FileBO.OWNER_ONLY, PosixFilePermissions.toString(Files.getPosixFilePermissions(output)));
        }
    }

    @Test
    void missingProgramUsesTheSameEnvironmentError() {
        List<String> command = List.of(directory.resolve("missing-program").toString());
        CliException interactive = assertThrows(CliException.class, () -> processBO.runInteractive(directory, command));
        CliException redirected = assertThrows(CliException.class,
                () -> processBO.runToFile(directory, command, directory.resolve("output")));
        assertEquals(CliException.ENVIRONMENT, interactive.exitCode());
        assertEquals(interactive.exitCode(), redirected.exitCode());
        assertEquals(interactive.getMessage(), redirected.getMessage());
        assertTrue(interactive.getMessage().contains("flnet doctor"));
    }
}

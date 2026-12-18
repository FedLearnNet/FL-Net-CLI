package bio.cosy.flnet.cli.helper;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TarHelperTest {

    @Test
    void packExcludesNamesInTheFolder() {
        assertEquals(List.of("env", "COPYFILE_DISABLE=1", "tar", "--no-xattrs", "--exclude=./backups", "-chf", "-", "-C", "/srv/client", "."),
                TarHelper.pack(Path.of("/srv/client"), "backups"));
        assertEquals(List.of("env", "COPYFILE_DISABLE=1", "tar", "--no-xattrs", "-chf", "-", "-C", "/models", "."),
                TarHelper.pack(Path.of("/models")));
    }

    @Test
    void unpackCreatesTheTarget() {
        assertEquals(List.of("sh", "-c", "mkdir -p \"$0\" && tar -C \"$0\" -xf -", "/flnet/files"), TarHelper.unpack("/flnet/files"));
    }
}

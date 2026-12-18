package bio.cosy.flnet.cli.helper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

// command lines that copy a folder through a pipe, e.g. into a container: pack on one side, unpack on the other
public final class TarHelper {

    private TarHelper() {
    }

    // the folder as tar on stdout, links followed; excluded are names in the folder, e.g. backups
    public static List<String> pack(Path directory, String... excluded) {
        // no macOS metadata files and attributes
        List<String> command = new ArrayList<>(List.of("env", "COPYFILE_DISABLE=1", "tar", "--no-xattrs"));
        for (String name : excluded) {
            command.add("--exclude=./" + name);
        }
        command.addAll(List.of("-chf", "-", "-C", directory.toString(), "."));
        return command;
    }

    // tar from stdin into the target folder, created if missing
    public static List<String> unpack(String target) {
        return List.of("sh", "-c", "mkdir -p \"$0\" && tar -C \"$0\" -xf -", target);
    }
}

package bio.cosy.flnet.cli.system;

import bio.cosy.flnet.cli.helper.CliException;
import jakarta.enterprise.context.ApplicationScoped;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The only place that reads and writes files and folders; BOs decide what is written.
 */
@ApplicationScoped
public class FileBO {
    public static final String OWNER_ONLY = "rw-------";
    public static final String READABLE = "rw-r--r--";
    public static final String EXECUTABLE = "rwxr-xr-x";
    public static final String OWNER_ONLY_DIRECTORY = "rwx------";

    public boolean exists(Path path) {
        return Files.exists(path, LinkOption.NOFOLLOW_LINKS);
    }

    public boolean isFile(Path path) {
        return Files.isRegularFile(path);
    }

    public boolean isDirectory(Path path) {
        return Files.isDirectory(path);
    }

    public boolean isSymbolicLink(Path path) {
        return Files.isSymbolicLink(path);
    }

    // the target of links; the path itself if it does not exist
    public Path realPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path.toAbsolutePath().normalize();
        }
    }

    // entries of a folder by name; none if it does not exist
    public List<Path> list(Path directory) {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.sorted().toList();
        } catch (IOException e) {
            throw failure("read", directory, e);
        }
    }

    // files below a folder, relative with '/'
    public List<String> listFiles(Path directory) {
        try (Stream<Path> walk = Files.walk(directory)) {
            return walk.filter(Files::isRegularFile)
                    .map(path -> directory.relativize(path).toString().replace('\\', '/'))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw failure("read", directory, e);
        }
    }

    public String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw failure("read", file, e);
        }
    }

    public byte[] readBytes(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw failure("read", file, e);
        }
    }

    public List<String> readLines(Path file) {
        return read(file).lines().toList();
    }

    public void write(Path file, String content) {
        try {
            createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw failure("write", file, e);
        }
    }

    public void write(Path file, String content, String permissions) {
        write(file, content);
        setPermissions(file, permissions);
    }

    public InputStream open(Path file) {
        try {
            return Files.newInputStream(file);
        } catch (IOException e) {
            throw failure("read", file, e);
        }
    }

    // packaged into the CLI, e.g. the deployment bundles
    public InputStream openResource(String path) {
        InputStream in = FileBO.class.getResourceAsStream(path);
        if (in == null) {
            throw new IllegalStateException("Resource " + path + " missing, the CLI was built incorrectly.");
        }
        return in;
    }

    public String readResource(String path) {
        try (InputStream in = openResource(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + path, e);
        }
    }

    public void copy(InputStream content, Path file) {
        try {
            createDirectories(file.toAbsolutePath().getParent());
            Files.copy(content, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw failure("write", file, e);
        }
    }

    // empty and readable by the owner only, e.g. for a dump with secrets
    public void createOwnerOnlyFile(Path file) {
        try {
            Files.deleteIfExists(file);
            Files.createFile(file);
        } catch (IOException e) {
            throw failure("create", file, e);
        }
        setPermissions(file, OWNER_ONLY);
    }

    /**
     * KEY=value lines; comments and blank lines are left out.
     */
    public Map<String, String> readEnv(Path file) {
        Map<String, String> result = new LinkedHashMap<>();
        if (!Files.exists(file)) {
            return result;
        }
        for (String line : readLines(file)) {
            String trimmed = line.strip();
            int eq = trimmed.indexOf('=');
            if (!trimmed.isEmpty() && !trimmed.startsWith("#") && eq >= 0) {
                result.put(trimmed.substring(0, eq).strip(), trimmed.substring(eq + 1).strip());
            }
        }
        return result;
    }

    // owner only, it may hold secrets
    public void writeEnv(Path file, Map<String, ?> variables, Map<String, String> comments) {
        StringBuilder text = new StringBuilder();
        variables.forEach((key, value) -> {
            if (comments.containsKey(key)) {
                text.append("# ").append(comments.get(key)).append('\n');
            }
            text.append(key).append('=').append(value == null ? "" : value).append('\n');
        });
        write(file, text.toString(), OWNER_ONLY);
    }

    public void writeEnv(Path file, Map<String, ?> variables) {
        writeEnv(file, variables, Map.of());
    }

    // a crash never leaves half a file
    public void writeAtomic(Path file, String content) {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw failure("write", file, e);
        }
    }

    public void createDirectories(Path directory) {
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            throw failure("create", directory, e);
        }
    }

    // e.g. backups and updates, which hold secrets
    public void createOwnerOnlyDirectory(Path directory) {
        createDirectories(directory);
        setPermissions(directory, OWNER_ONLY_DIRECTORY);
    }

    public Path createTempDirectory(String prefix) {
        try {
            return Files.createTempDirectory(prefix);
        } catch (IOException e) {
            throw new CliException("Could not create a temporary directory: " + e.getMessage(), CliException.ENVIRONMENT);
        }
    }

    public void createSymbolicLink(Path link, Path target) {
        try {
            createDirectories(link.getParent());
            Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException e) {
            throw new CliException("Could not link " + target + " into " + link + ": " + e.getMessage(), CliException.ENVIRONMENT);
        }
    }

    /**
     * Copies a directory tree with its permissions; top level entries named in skip are left out.
     */
    public void copyTree(Path source, Path target, List<String> skip) {
        try (Stream<Path> paths = Files.walk(source)) {
            for (Path path : paths.toList()) {
                Path relative = source.relativize(path);
                if (relative.getNameCount() > 0 && skip.contains(relative.getName(0).toString())) {
                    continue;
                }
                Path destination = target.resolve(relative.toString());
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectories(destination);
                } else {
                    Files.copy(path, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES,
                            LinkOption.NOFOLLOW_LINKS);
                }
            }
        } catch (IOException e) {
            throw new CliException("Could not copy " + source + " to " + target + ": " + e.getMessage(), CliException.ENVIRONMENT);
        }
    }

    // a file, a link (not its target) or a folder with everything in it
    public void delete(Path path) {
        if (!exists(path)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(path)) {
            for (Path entry : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(entry);
            }
        } catch (IOException e) {
            throw failure("delete", path, e);
        }
    }

    /**
     * Held until closed; null while another process holds it.
     */
    public Closeable tryLock(Path file) {
        try {
            FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            if (channel.tryLock() == null) {
                channel.close();
                return null;
            }
            return channel;
        } catch (IOException e) {
            throw failure("lock", file, e);
        }
    }

    public void setPermissions(Path path, String permissions) {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions));
        } catch (UnsupportedOperationException _) {
            // no POSIX permissions on this file system
        } catch (IOException e) {
            throw failure("set the permissions of", path, e);
        }
    }

    private static CliException failure(String action, Path path, IOException e) {
        return new CliException("Could not " + action + " " + path + ": " + e.getMessage(), CliException.ENVIRONMENT);
    }
}

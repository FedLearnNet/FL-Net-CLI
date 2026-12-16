package bio.cosy.flnet.cli.deploy.bundle;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The deployment files (compose, nginx, scripts) of a kind, embedded or from --bundle-dir.
 */
@ApplicationScoped
public class DeploymentBundleBO {

    @Inject
    FileBO fileBO;

    public InstallResult install(DeploymentKind kind, Path target, Path bundleDir, boolean overwrite) {
        List<String> written = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        fileBO.createDirectories(target);
        for (String file : files(kind, bundleDir)) {
            Path destination = target.resolve(file).normalize();
            if (!destination.startsWith(target)) {
                throw new IllegalStateException("Bundle entry escapes target directory: " + file);
            }
            if (fileBO.exists(destination) && !overwrite) {
                kept.add(file);
                continue;
            }
            try (InputStream in = open(kind, bundleDir, file)) {
                fileBO.copy(in, destination);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot write deployment files to " + target, e);
            }
            if (file.endsWith(".sh")) {
                fileBO.setPermissions(destination, FileBO.EXECUTABLE);
            }
            written.add(file);
        }
        return new InstallResult(written, kept);
    }

    public void requireScopedContainerNames(BaseFLNetDeployableInstance instance) {
        Path compose = instance.getComposeFile();
        List<String> fixed = fileBO.readLines(compose).stream()
                .map(String::strip)
                .filter(line -> line.startsWith("container_name:") && !line.contains("${COMPOSE_PROJECT_NAME}"))
                .toList();
        if (!fixed.isEmpty()) {
            throw new CliException(compose + " uses fixed container names (" + String.join(", ", fixed)
                    + "), so only one instance can run per machine. Re-run init with --refresh-files to get "
                    + "deployment files that support named instances.", CliException.ENVIRONMENT);
        }
    }

    List<String> files(DeploymentKind kind, Path bundleDir) {
        if (bundleDir != null) {
            if (!fileBO.isFile(bundleDir.resolve("docker-compose.yml"))) {
                throw CliException.usage("--bundle-dir '" + bundleDir + "' does not contain a docker-compose.yml.");
            }
            return fileBO.listFiles(bundleDir).stream().filter(DeploymentBundleBO::isDeploymentFile).toList();
        }
        return fileBO.readResource("/bundles/" + kind.bundle() + ".manifest").lines()
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .toList();
    }

    static boolean isDeploymentFile(String relative) {
        String name = relative.substring(relative.lastIndexOf('/') + 1);
        boolean dataDir = (relative.startsWith("umls/") || relative.startsWith("sapbert/")) && !name.equals(".gitignore");
        return !relative.equals(".env") && !relative.startsWith("env/") && !relative.startsWith(".flnet/") && !dataDir
                && !name.endsWith(".pem") && !name.endsWith(".key") && !name.equals("san.cnf")
                && !name.equals(".DS_Store");
    }

    private InputStream open(DeploymentKind kind, Path bundleDir, String file) {
        if (bundleDir != null) {
            return fileBO.open(bundleDir.resolve(file));
        }
        return fileBO.openResource("/bundles/" + kind.bundle() + "/" + file);
    }
}

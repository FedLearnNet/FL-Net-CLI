package bio.cosy.flnet.cli.migration;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.ReleaseVersion;
import bio.cosy.flnet.cli.helper.VersionProvider;
import tools.jackson.core.type.TypeReference;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public final class MigrationHelper {

    // resource folder with a folder of steps per release
    public static final String ROOT = "/migrations/";
    // the steps.json files, as resources can not be listed in a jar
    public static final String MANIFEST = ROOT + "manifest";
    public static final TypeReference<List<MigrationStep>> STEPS = new TypeReference<>() {
    };

    public static Optional<ReleaseVersion> installedVersion(BaseFLNetDeployableInstance instance) {
        Optional<ReleaseVersion> recorded = ReleaseVersion.parse(instance.getFlnetVersion());
        if (recorded.isPresent()) {
            return recorded;
        }
        return ReleaseVersion.parse(instance.getImageTag()).map(ReleaseVersion::release);
    }

    public static ReleaseVersion targetVersion() {
        return VersionProvider.release().orElseThrow(() -> new CliException("The version of this flnet ("
                + VersionProvider.version() + ") is no release, so it has no migrations."));
    }

    // the steps of the kind after from up to to, oldest first
    public static List<MigrationStep> select(List<MigrationStep> steps, DeploymentKind kind, ReleaseVersion from, ReleaseVersion to) {
        return steps.stream()
                .filter(step -> step.appliesTo(kind))
                .filter(step -> step.releaseVersion().compareTo(from) > 0 && step.releaseVersion().compareTo(to) <= 0)
                .sorted(Comparator.comparing(MigrationStep::releaseVersion))
                .toList();
    }

    public static void show(List<MigrationStep> steps) {
        steps.forEach(step -> {
            ConsoleHelper.info(step.label());
            step.details().forEach(line -> ConsoleHelper.info("    " + line));
        });
    }
}

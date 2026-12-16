package bio.cosy.flnet.cli.migration;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.ReleaseVersion;
import bio.cosy.flnet.cli.migration.keycloak.KeycloakMigrationBO;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.util.List;
import java.util.Optional;

@Command(name = "migrate",
        description = {"Bring the deployment to this flnet: the migration steps of every release after the one it has "
                + "(FLNET_VERSION in .env), e.g. renamed settings or database fixes, and the Keycloak realm, which Keycloak "
                + "imports only into a new database. Each step is asked for; the deployment runs afterwards.",
                "'upgrade apply' runs the same. Back up first with 'backup'."},
        footer = {"", "Examples:", "  flnet client migrate --dry-run", "  flnet client migrate --from 1.1.0",
                "  flnet platform migrate --yes"})
public class MigrateCommand extends BaseInstanceCommand {

    @Option(names = "--from", paramLabel = "<version>",
            description = "Release the deployment has, e.g. to repeat steps answered with no. Default: FLNET_VERSION in .env.")
    String from;

    @Option(names = "--dry-run", description = "Only show the steps and the changes to the Keycloak realm.")
    boolean dryRun;

    @Option(names = "--skip-keycloak", description = "Leave the Keycloak realm as it is.")
    boolean skipKeycloak;

    @Option(names = "--wait-timeout", paramLabel = "<seconds>", defaultValue = "300",
            description = "Seconds the services may take to become healthy. Default: ${DEFAULT-VALUE}.")
    int waitTimeout;

    @Inject
    MigrationBO migrationBO;

    @Inject
    KeycloakMigrationBO keycloakMigrationBO;

    @Override
    public Integer call() {
        BaseFLNetDeployableInstance selected = instance();
        ReleaseVersion to = MigrationHelper.targetVersion();
        Optional<ReleaseVersion> known;
        String unknown;
        if (from == null) {
            known = MigrationHelper.installedVersion(selected);
            unknown = "The release of " + selected.getLabel() + " is unknown (no FLNET_VERSION, images '" + selected.getImageTag()
                    + "'). Pass the release it was set up or last upgraded with, e.g. --from 1.1.0.";
        } else {
            known = ReleaseVersion.parse(from);
            unknown = "--from '" + from + "' is no version such as 1.1.0.";
        }
        ReleaseVersion installed = known.map(ReleaseVersion::release).orElseThrow(() -> CliException.usage(unknown));
        boolean running = composeBO.isRunning(selected);
        List<MigrationStep> steps = migrationBO.plan(selected.getKind(), installed, to, !skipKeycloak);
        if (steps.isEmpty()) {
            ConsoleHelper.success(selected.getLabel() + " needs no migration from " + installed + " to " + to + ".");
            return 0;
        }
        ConsoleHelper.heading("Migrating " + selected.getLabel() + " from " + installed + " to " + to);
        if (dryRun) {
            MigrationHelper.show(steps);
            if (!skipKeycloak && running) {
                keycloakMigrationBO.showRealm(selected);
            }
            return 0;
        }
        List<MigrationStep> chosen = migrationBO.choose(steps, interaction.yes);
        migrationBO.applyFiles(selected.getDirectory(), chosen);
        BaseFLNetDeployableInstance migrated = deploymentsBO.bo(selected.getKind()).saveMigrated(selected.getDirectory(), null, false);
        // started to apply changed files and for the steps that need the services
        if (chosen.stream().anyMatch(MigrationStep::needsRunning) || running && !chosen.isEmpty()) {
            composeBO.up(migrated, false, waitTimeout);
            migrationBO.applyRunning(migrated, chosen);
        }
        ConsoleHelper.success(selected.getLabel() + " is migrated to " + to + ".");
        return 0;
    }
}

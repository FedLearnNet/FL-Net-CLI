package bio.cosy.flnet.cli.deploy.upgrade;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentRuntime;
import bio.cosy.flnet.cli.deploy.backup.BackupBO;
import bio.cosy.flnet.cli.deploy.compose.ComposeBO;
import bio.cosy.flnet.cli.deploy.compose.ComposeBoxBO;
import bio.cosy.flnet.cli.deploy.instance.bo.BaseFLNetDeploymentBO;
import bio.cosy.flnet.cli.deploy.instance.bo.FLNetDeploymentsBO;
import bio.cosy.flnet.cli.deploy.runtime.DeploymentBox;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.ReleaseVersion;
import bio.cosy.flnet.cli.helper.VersionProvider;
import bio.cosy.flnet.cli.migration.MigrationBO;
import bio.cosy.flnet.cli.migration.MigrationHelper;
import bio.cosy.flnet.cli.migration.MigrationStep;
import bio.cosy.flnet.cli.network.FLNetNetworkBO;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Upgrades a deployment to the version of this flnet. The steps run apart, e.g. in containers of orch-api, so
 * updates/state.json carries what the last one did; an interrupted upgrade is rolled back first.
 */
@ApplicationScoped
public class UpgradeBO {

    @Inject
    FileBO fileBO;

    private static final String LOCK_FILE = "upgrade.lock";

    @Inject
    BackupStateSaver backupStateSaver;

    @Inject
    FLNetDeploymentsBO deploymentsBO;

    @Inject
    FLNetNetworkBO networkBO;

    @Inject
    ComposeBO composeBO;

    @Inject
    ComposeBoxBO composeBoxBO;

    @Inject
    MigrationBO migrationBO;

    @Inject
    UpgradeBackupBO upgradeBackupBO;

    @Inject
    RestoreBO restoreBO;

    /**
     * False if an apply failed and went back to the backup.
     */
    public boolean run(Path directory, UpgradeStep step, int waitSeconds, boolean migrateKeycloak, boolean allSteps) {
        BaseFLNetDeploymentBO<?> bo = deploymentsBO.bo(deploymentsBO.kindOf(directory));
        Path updates = directory.resolve(BackupBO.UPDATES_DIRECTORY);
        fileBO.createOwnerOnlyDirectory(updates);
        try (Closeable lock = fileBO.tryLock(updates.resolve(LOCK_FILE))) {
            if (lock == null) {
                throw new CliException("Another upgrade runs for this deployment.");
            }
            UpgradeState state = backupStateSaver.load(updates);
            if (restoreBO.recover(bo, directory, state, waitSeconds) && step == UpgradeStep.ROLLBACK) {
                return true;
            }
            return switch (step) {
                case PREPARE -> prepare(bo, directory, state);
                case APPLY -> apply(bo, directory, state, waitSeconds, migrateKeycloak, allSteps);
                case ROLLBACK -> restoreBO.rollback(bo, directory, state, waitSeconds);
            };
        } catch (IOException e) {
            throw new CliException("Could not lock " + updates + ": " + e.getMessage(), CliException.ENVIRONMENT);
        }
    }

    private <T extends BaseFLNetDeployableInstance> boolean prepare(BaseFLNetDeploymentBO<T> bo, Path directory, UpgradeState state) {
        T instance = bo.loadInitialized(directory);
        String target = networkBO.imageTag();
        Optional<ReleaseVersion> installed = ReleaseVersion.parse(instance.getImageTag());
        Optional<ReleaseVersion> wanted = ReleaseVersion.parse(target);
        if (installed.isPresent() && wanted.isPresent() && wanted.get().compareTo(installed.get()) <= 0) {
            throw CliException.usage(target + " is not newer than the installed " + instance.getImageTag() + ".");
        }
        state.setFlNetSoftwareVersion(target);
        state.setBackup(null);
        state.start(UpgradeStep.PREPARE, null);
        backupStateSaver.save(directory, state);
        // pulled in a copy while nothing changes; the temp directory is owner only, the copy holds the secrets
        Path copy = fileBO.createTempDirectory("flnet-upgrade-");
        try {
            backupStateSaver.saveAll(directory, copy);
            T staged = bo.load(copy, instance.getName());
            staged.useImageTag(target);
            bo.write(staged, true, null);
            // a box cannot see the copy, so its daemon pulls the images by name
            Optional<DeploymentBox> box = composeBoxBO.getBox(instance);
            if (box.isEmpty()) {
                composeBO.pull(staged);
            } else if (box.get().runtime() == DeploymentRuntime.DIND && box.get().isRunning(instance)) {
                composeBO.pullImages(instance, composeBO.images(copy));
            } else {
                ConsoleHelper.info("The images of " + target + " are pulled on apply.");
            }
        } catch (RuntimeException e) {
            backupStateSaver.fail(directory, state, "Prepare failed: " + e.getMessage());
            throw e;
        } finally {
            fileBO.delete(copy);
        }
        state.setDone(true);
        backupStateSaver.save(directory, state);
        return true;
    }

    private <T extends BaseFLNetDeployableInstance> boolean apply(BaseFLNetDeploymentBO<T> bo, Path directory, UpgradeState state,
                                                                  int waitSeconds, boolean migrateKeycloak, boolean allSteps) {
        String target = networkBO.imageTag();
        if (!state.finished(UpgradeStep.PREPARE) || !target.equals(state.getFlNetSoftwareVersion())) {
            throw CliException.usage(target + " is not prepared, run 'flnet upgrade prepare' first.");
        }
        T instance = bo.loadInitialized(directory);
        // asked before anything changes
        List<MigrationStep> migration = migrationBO.choose(migrationSteps(instance, migrateKeycloak), allSteps);
        state.start(UpgradeStep.APPLY, null);
        backupStateSaver.save(directory, state);
        state.setBackup(upgradeBackupBO.createAutobackup(instance, directory, state));
        backupStateSaver.save(directory, state);
        try {
            migrationBO.applyFiles(directory, migration);
            T migrated = bo.saveMigrated(directory, target, true);
            composeBO.up(migrated, false, waitSeconds);
            migrationBO.applyRunning(migrated, migration);
        } catch (RuntimeException e) {
            ConsoleHelper.error("Upgrade to " + target + " failed: " + e.getMessage());
            restoreBO.restore(bo, directory, state, e.getMessage(), waitSeconds);
            return false;
        }
        state.setDone(true);
        backupStateSaver.save(directory, state);
        upgradeBackupBO.prune(instance);
        ConsoleHelper.success("Upgraded to " + target + ".");
        return true;
    }

    // steps of the releases after the one of the deployment; none if that is unknown
    private List<MigrationStep> migrationSteps(BaseFLNetDeployableInstance instance, boolean keycloak) {
        Optional<ReleaseVersion> from = MigrationHelper.installedVersion(instance);
        Optional<ReleaseVersion> to = VersionProvider.release();
        if (from.isPresent() && to.isPresent()) {
            return migrationBO.plan(instance.getKind(), from.get(), to.get(), keycloak);
        }
        ConsoleHelper.warn("The release of the deployment or of this flnet is unknown, so only the Keycloak realm is migrated. "
                + "Run '" + instance.getKind().command("migrate --from <release>") + "' for the other steps.");
        List<MigrationStep> steps = new ArrayList<>();
        if (keycloak) {
            steps.add(MigrationStep.keycloak());
        }
        return steps;
    }
}

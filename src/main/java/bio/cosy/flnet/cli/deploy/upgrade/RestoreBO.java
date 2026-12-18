package bio.cosy.flnet.cli.deploy.upgrade;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.backup.BackupBO;
import bio.cosy.flnet.cli.deploy.compose.ComposeBO;
import bio.cosy.flnet.cli.deploy.instance.bo.BaseFLNetDeploymentBO;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Path;

@ApplicationScoped
public class RestoreBO {

    @Inject
    BackupBO backupBO;

    @Inject
    ComposeBO composeBO;

    @Inject
    BackupStateSaver backupStateSaver;

    public <T extends BaseFLNetDeployableInstance> boolean rollback(BaseFLNetDeploymentBO<T> bo, Path directory, UpgradeState state,
                                                                    int waitSeconds) {
        if (!state.finished(UpgradeStep.APPLY) || state.getBackup() == null) {
            throw CliException.usage("Nothing to roll back, the last step was " + state.getStep() + ".");
        }
        restore(bo, directory, state, "rollback requested", waitSeconds);
        return true;
    }

    // finishes an interrupted step (crash, reboot); true if it rolled back
    public <T extends BaseFLNetDeployableInstance> boolean recover(BaseFLNetDeploymentBO<T> bo, Path directory, UpgradeState state,
                                                                   int waitSeconds) {
        // an unfinished prepare changed nothing
        if (state.isDone() || state.getStep() == null || state.getStep() == UpgradeStep.PREPARE) {
            return false;
        }
        if (state.getStep() == UpgradeStep.APPLY && state.getBackup() == null) {
            // died during the backup, nothing changed; the next backup removes the incomplete one
            state.start(UpgradeStep.PREPARE, null);
            state.setDone(true);
            backupStateSaver.save(directory, state);
            return false;
        }
        ConsoleHelper.warn("The upgrade to " + state.getFlNetSoftwareVersion() + " did not finish, rolling back.");
        restore(bo, directory, state, "the upgrade was interrupted", waitSeconds);
        return true;
    }

    public <T extends BaseFLNetDeployableInstance> void restore(BaseFLNetDeploymentBO<T> bo, Path directory, UpgradeState state,
                                                                String reason, int waitSeconds) {
        state.start(UpgradeStep.ROLLBACK, reason);
        backupStateSaver.save(directory, state);
        try {
            backupBO.restore(bo.loadInitialized(directory), state.getBackup());
            // from the restored files, until every service is healthy
            T restored = bo.loadInitialized(directory);
            composeBO.up(restored, false, waitSeconds);
            state.setLastLogMessage("Rolled back to " + restored.getImageTag() + ": " + reason);
        } catch (RuntimeException e) {
            // stays not done, the next run tries again
            backupStateSaver.fail(directory, state, "Rollback failed after '" + reason + "': " + e.getMessage()
                    + ". The backup is backups/" + state.getBackup() + ".");
            throw e;
        }
        state.setDone(true);
        backupStateSaver.save(directory, state);
    }
}

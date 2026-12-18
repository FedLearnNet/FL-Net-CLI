package bio.cosy.flnet.cli.deploy.backup;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

@Command(name = "restore",
        description = {"Put a backup back and start the deployment again: the databases and, for a backup made with --all, "
                + "the configuration and secrets. Everything written since the backup is lost.",
                "At top level, as the Admin Center runs it, --dir names the deployment."},
        footer = {"", "Examples:", "  flnet client restore backup_2026-11-26_14-24-31",
                "  flnet restore backup_2026-11-26_14-24-31 --dir ~/fl-net/clients/default"})
public class RestoreCommand extends BaseInstanceCommand {

    @Parameters(paramLabel = "<backup>", description = "Name of the backup in backups/.")
    String backupName;

    @Option(names = "--wait-timeout", paramLabel = "<seconds>", defaultValue = "300",
            description = "Seconds the services may take to become healthy. Default: ${DEFAULT-VALUE}.")
    int waitTimeout;

    @Inject
    BackupBO backupBO;

    @Override
    public Integer call() {
        BaseFLNetDeployableInstance selected = instance();
        ConsoleHelper.warn("This replaces ALL data of " + selected.getLabel() + " with backup " + backupName
                + ". Everything written since then is lost.");
        prompter.requireConfirmation("Restore the backup?");
        DeploymentBackup backup = backupBO.restore(selected, backupName);
        // the files of the backup may hold another configuration
        BaseFLNetDeployableInstance restored = deploymentsBO.bo(selected.getKind()).load(selected.getDirectory(), selected.getName());
        composeBO.up(restored, false, waitTimeout);
        printSuccess(backup, selected);
        return 0;
    }

    private void printSuccess(DeploymentBackup backup, BaseFLNetDeployableInstance selected) {
        String msg = selected.getLabel() + " runs on backup " + backup.getName();
        if (backup.getVersion() != null) {
            msg += " (" + backup.getVersion() + ").";
        }
        ConsoleHelper.success(msg);

    }
}

package bio.cosy.flnet.cli.deploy.backup;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.util.stream.Collectors;

@Command(name = "backup",
        description = {"Dump the databases of the deployment into backups/<backup>; with --all also copy the deployment "
                + "directory (configuration and secrets).",
                "Databases are the Postgres services of the deployment. The deployment has to run.",
                "At top level, as the Admin Center runs it, --dir names the deployment."},
        footer = {"", "Examples:", "  flnet client backup", "  flnet backup --all --dir ~/fl-net/clients/default"})
public class BackupCommand extends BaseInstanceCommand {

    @Parameters(paramLabel = "<backup>", arity = "0..1", description = "Name of the backup. Default: backup_<date>_<time> (UTC).")
    String backupName;

    @Option(names = "--all", description = "Also back up the deployment directory: configuration and secrets.")
    boolean all;

    @Inject
    BackupBO backupBO;

    @Override
    public Integer call() {
        BaseFLNetDeployableInstance selected = instance();
        DeploymentBackup backup = backupBO.create(selected, backupName, all);
        printSuccess(backup, selected);
        ConsoleHelper.info((all ? "It holds the secrets of the deployment. " : "") + "Restore it with:");
        ConsoleHelper.command(command("restore " + backup.getName()));
        return 0;
    }

    private void printSuccess(DeploymentBackup backup, BaseFLNetDeployableInstance selected) {
        String databases = backup.getDatabases().stream().map(DatabaseDump::getDatabase).collect(Collectors.joining(", "));
        String dir = BackupHelper.backupsDir(selected, backup).toString();

        String msg = "Backup " + backup.getName() + " in " + dir;
        if (databases.isEmpty()) {
            msg += " (no database).";
        } else {
            msg += " (" + databases + ").";
        }
        ConsoleHelper.success(msg);

    }
}

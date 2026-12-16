package bio.cosy.flnet.cli.deploy.instance;

import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.deploy.backup.BackupCommand;
import bio.cosy.flnet.cli.deploy.backup.RestoreCommand;
import bio.cosy.flnet.cli.deploy.compose.CleanCommand;
import bio.cosy.flnet.cli.deploy.compose.ComposeCommand;
import bio.cosy.flnet.cli.deploy.compose.DownCommand;
import bio.cosy.flnet.cli.deploy.compose.LogsCommand;
import bio.cosy.flnet.cli.deploy.compose.PullCommand;
import bio.cosy.flnet.cli.deploy.compose.RestartCommand;
import bio.cosy.flnet.cli.deploy.compose.StatusCommand;
import bio.cosy.flnet.cli.deploy.compose.StopCommand;
import bio.cosy.flnet.cli.deploy.compose.UpCommand;
import bio.cosy.flnet.cli.migration.MigrateCommand;

import java.util.List;

/**
 * 'flnet client' or 'flnet platform'; both get these subcommands after their own (see CommandLineProducer).
 */
public interface DeploymentGroup {
    List<Class<?>> SHARED_SUBCOMMANDS = List.of(
            ListInstancesCommand.class,
            InfoCommand.class,
            UpCommand.class,
            DownCommand.class,
            PullCommand.class,
            StopCommand.class,
            RestartCommand.class,
            CleanCommand.class,
            StatusCommand.class,
            LogsCommand.class,
            ComposeCommand.class,
            BackupCommand.class,
            RestoreCommand.class,
            MigrateCommand.class);

    DeploymentKind kind();
}

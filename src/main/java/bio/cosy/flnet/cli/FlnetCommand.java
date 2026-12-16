package bio.cosy.flnet.cli;

import bio.cosy.flnet.cli.client.ClientCommand;
import bio.cosy.flnet.cli.deploy.backup.BackupCommand;
import bio.cosy.flnet.cli.deploy.backup.RestoreCommand;
import bio.cosy.flnet.cli.deploy.instance.ListCommand;
import bio.cosy.flnet.cli.deploy.upgrade.UpgradeCommand;
import bio.cosy.flnet.cli.diagnostics.DoctorCommand;
import bio.cosy.flnet.cli.helper.VersionProvider;
import bio.cosy.flnet.cli.platform.PlatformCommand;
import bio.cosy.flnet.cli.tool.ToolCommand;
import io.quarkus.picocli.runtime.annotations.TopCommand;
import picocli.AutoComplete;
import picocli.CommandLine.Command;
import picocli.CommandLine.ScopeType;

@TopCommand
@Command(name = "flnet",
        mixinStandardHelpOptions = true,
        // --help/--version and the help layout apply to every subcommand
        scope = ScopeType.INHERIT,
        usageHelpAutoWidth = true,
        versionProvider = VersionProvider.class,
        description = {
                "Command line tool for FL-Net, the open federated learning network.",
                "Set up a FL-Net Platform or Client with docker compose, and create new FL-Net tools."
        },
        subcommands = {
                ClientCommand.class,
                PlatformCommand.class,
                ToolCommand.class,
                ListCommand.class,
                DoctorCommand.class,
                UpgradeCommand.class,
                BackupCommand.class,
                RestoreCommand.class,
                AutoComplete.GenerateCompletion.class,
        },
        footer = {
                "",
                "Get started:",
                "  flnet doctor               check prerequisites",
                "  flnet client init          set up a client that joins a network; --dind or --kubernetes for its own Docker",
                "  flnet platform init        set up your own network platform",
                "  flnet tool create <name>   start a new tool project",
                "  flnet list                 show all clients and platforms on this machine",
                "  flnet upgrade              check for a newer flnet; with prepare|apply --dir: upgrade a deployment",
                "  flnet backup --dir <dir>   back up the databases of a deployment; --all with configuration and secrets",
                "  flnet restore <backup> --dir <dir>   put a backup back and start the deployment again",
                "  flnet client migrate                 run the migration steps of newer releases and the Keycloak realm",
                "",
                "Settings: ~/.config/flnet/application.properties (see flnet.* in the built-in application.properties)",
                "",
                "Documentation: ${bundle:flnet.documentation-url}"
        })
public class FlnetCommand {
}

package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import bio.cosy.flnet.cli.deploy.instance.bo.InstanceLinkBO;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "clean",
        description = {"Remove containers, networks and volumes (ALL data) of this deployment for a fresh start.",
                "With --purge also delete its directory (configuration and secrets), so it is gone from 'list'."})
public class CleanCommand extends BaseInstanceCommand {

    @Option(names = "--images", description = "Also remove the images (other instances of the same kind pull them again on 'up').")
    boolean images;

    @Option(names = "--purge", description = "Also delete the deployment directory, including .env and all secrets.")
    boolean purge;

    @Inject
    InstanceLinkBO linkBO;

    @Override
    public Integer call() {
        BaseFLNetDeployableInstance selected = instance();
        ConsoleHelper.warn("This permanently deletes ALL data of " + selected.getLabel()
                + " (users, cohorts, learning results, databases) and removes its containers" + (images ? " and images." : "."));
        if (purge) {
            ConsoleHelper.warn("--purge also deletes " + selected.getDirectory() + " with its configuration and secrets.");
        }
        prompter.requireConfirmation(purge ? "Delete all data and the configuration?" : "Delete all data?");
        composeBO.clean(selected, images);
        if (purge) {
            linkBO.delete(deploymentsBO.bo(selected.getKind()), selected);
            ConsoleHelper.success(selected.getKind().displayName() + " '" + selected.getName() + "' is removed completely.");
        } else {
            ConsoleHelper.success("Removed containers and data. The configuration is kept; start fresh with:");
            ConsoleHelper.command(command("up"));
        }
        return 0;
    }
}

package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "down", description = "Stop the deployment. Data is kept unless --volumes is given.")
public class DownCommand extends BaseInstanceCommand {

    @Option(names = {"-v", "--volumes"}, description = "Also delete all volumes, i.e. ALL data of this deployment.")
    boolean volumes;

    @Override
    public Integer call() {
        BaseFLNetDeployableInstance selected = instance();
        if (volumes) {
            ConsoleHelper.warn("--volumes permanently deletes ALL data of " + selected.getLabel()
                    + " (users, cohorts, learning results, databases).");
            prompter.requireConfirmation("Delete all data?");
        }
        composeBO.down(selected, volumes);
        return 0;
    }
}

package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "pull",
        description = "Download the latest images. A running deployment is recreated with them, unless --no-restart is given.")
public class PullCommand extends BaseInstanceCommand {

    @Option(names = "--no-restart", description = "Only download; the new images are used on the next 'up'.")
    boolean noRestart;

    @Override
    public Integer call() {
        BaseFLNetDeployableInstance selected = instance();
        composeBO.pull(selected);
        if (!noRestart && composeBO.isRunning(selected)) {
            composeBO.up(selected, false, null);
            return 0;
        }
        ConsoleHelper.success("Images of " + selected.getLabel() + " are up to date. Start or recreate the containers with:");
        ConsoleHelper.command(command("up"));
        return 0;
    }
}

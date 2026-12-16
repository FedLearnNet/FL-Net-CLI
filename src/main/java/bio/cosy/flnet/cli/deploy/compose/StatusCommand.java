package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import picocli.CommandLine.Command;

@Command(name = "status", description = "Show the state of all services.")
public class StatusCommand extends BaseInstanceCommand {
    @Override
    public Integer call() {
        composeBO.status(instance());
        return 0;
    }
}

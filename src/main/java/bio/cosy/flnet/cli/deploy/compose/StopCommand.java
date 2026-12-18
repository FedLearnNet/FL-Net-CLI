package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;

@Command(name = "stop", description = "Stop the containers without removing them. Continue with 'up' or 'restart'.")
public class StopCommand extends BaseInstanceCommand {

    @Mixin
    ServiceOptions serviceOptions;

    @Override
    public Integer call() {
        composeBO.stop(instance(), serviceOptions.services);
        return 0;
    }
}

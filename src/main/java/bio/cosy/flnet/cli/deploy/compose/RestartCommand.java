package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;

@Command(name = "restart",
        description = {"Restart the containers as they are.", "Changes of .env or new images need 'up' instead, which recreates changed containers."})
public class RestartCommand extends BaseInstanceCommand {

    @Mixin
    ServiceOptions serviceOptions;

    @Override
    public Integer call() {
        composeBO.restart(instance(), serviceOptions.services);
        return 0;
    }
}

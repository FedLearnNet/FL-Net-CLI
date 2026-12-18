package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "up", description = "Start (or apply configuration changes to) the deployment in the background.")
public class UpCommand extends BaseInstanceCommand {

    @Option(names = "--pull", description = "Pull the latest images before starting.")
    boolean pull;

    @Option(names = "--wait", description = "Wait until every service runs and is healthy; fails otherwise.")
    boolean waitHealthy;

    @Option(names = "--wait-timeout", paramLabel = "<seconds>", defaultValue = "300",
            description = "Seconds --wait may take. Default: ${DEFAULT-VALUE}.")
    int waitTimeout;

    @Override
    public Integer call() {
        composeBO.up(instance(), pull, waitHealthy ? waitTimeout : null);
        if (waitHealthy) {
            ConsoleHelper.success(instance().getLabel() + " is running.");
        } else {
            ConsoleHelper.success(instance().getLabel() + " is starting.");
            ConsoleHelper.info("Follow the startup with:");
            ConsoleHelper.command(command("logs -f"));
        }
        return 0;
    }
}

package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

@Command(name = "logs", description = "Show service logs.")
public class LogsCommand extends BaseInstanceCommand {

    @Option(names = {"-f", "--follow"}, description = "Follow the log output.")
    boolean follow;

    @Option(names = "--tail", paramLabel = "<n>", defaultValue = "200", description = "Lines per service to show. Default: ${DEFAULT-VALUE}.")
    String tail;

    @Mixin
    ServiceOptions serviceOptions;

    @Override
    public Integer call() {
        composeBO.logs(instance(), tail, follow, serviceOptions.services);
        return 0;
    }
}

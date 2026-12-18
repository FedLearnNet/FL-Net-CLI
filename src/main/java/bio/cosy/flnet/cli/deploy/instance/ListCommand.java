package bio.cosy.flnet.cli.deploy.instance;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.compose.ComposeBO;
import bio.cosy.flnet.cli.deploy.instance.bo.FLNetDeploymentsBO;
import bio.cosy.flnet.cli.deploy.instance.helper.InstanceReportHelper;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;

import java.util.List;
import java.util.concurrent.Callable;

@Command(name = "list", aliases = "ls", description = "List all FL-Net platforms and clients on this machine.")
public class ListCommand implements Callable<Integer> {

    @Inject
    FLNetDeploymentsBO deploymentsBO;

    @Inject
    ComposeBO composeBO;

    @Override
    public Integer call() {
        List<BaseFLNetDeployableInstance> all = deploymentsBO.listAll();
        if (all.isEmpty()) {
            ConsoleHelper.info("Nothing is set up on this machine yet (" + deploymentsBO.home() + ").");
            ConsoleHelper.info("Get started with 'flnet client init' or 'flnet platform init'.");
            return 0;
        }
        InstanceReportHelper.table(composeBO, all);
        return 0;
    }
}

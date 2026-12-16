package bio.cosy.flnet.cli.deploy.instance;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.compose.ComposeBO;
import bio.cosy.flnet.cli.deploy.instance.bo.BaseFLNetDeploymentBO;
import bio.cosy.flnet.cli.deploy.instance.bo.FLNetDeploymentsBO;
import bio.cosy.flnet.cli.deploy.instance.helper.InstanceReportHelper;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.ParentCommand;

import java.util.List;
import java.util.concurrent.Callable;

@Command(name = "list", aliases = "ls", description = "List all instances on this machine.")
public class ListInstancesCommand implements Callable<Integer> {

    @ParentCommand
    DeploymentGroup parent;

    @Inject
    FLNetDeploymentsBO deploymentsBO;

    @Inject
    ComposeBO composeBO;

    @Override
    public Integer call() {
        BaseFLNetDeploymentBO<?> bo = deploymentsBO.bo(parent.kind());
        List<? extends BaseFLNetDeployableInstance> all = bo.list();
        if (all.isEmpty()) {
            InstanceReportHelper.noInstances(bo);
        } else {
            InstanceReportHelper.table(composeBO, all);
        }
        return 0;
    }
}

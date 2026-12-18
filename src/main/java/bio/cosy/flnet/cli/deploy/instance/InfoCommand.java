package bio.cosy.flnet.cli.deploy.instance;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.compose.ComposeBO;
import bio.cosy.flnet.cli.deploy.instance.bo.BaseFLNetDeploymentBO;
import bio.cosy.flnet.cli.deploy.instance.bo.FLNetDeploymentsBO;
import bio.cosy.flnet.cli.deploy.instance.bo.InstanceSelectionBO;
import bio.cosy.flnet.cli.deploy.instance.helper.InstanceReportHelper;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;

import java.util.List;
import java.util.concurrent.Callable;

@Command(name = "info",
        description = "Show an instance in detail. With several instances and no --name, lists them instead.")
public class InfoCommand implements Callable<Integer> {

    @Option(names = "--env", description = "Also list every .env variable with its value and what it means.")
    boolean env;

    @ParentCommand
    DeploymentGroup parent;

    @Mixin
    InstanceOptions instanceOptions;

    @Inject
    FLNetDeploymentsBO deploymentsBO;

    @Inject
    ComposeBO composeBO;

    @Inject
    InstanceSelectionBO selectionBO;

    @Override
    public Integer call() {
        BaseFLNetDeploymentBO<?> bo = deploymentsBO.bo(parent.kind());
        if (instanceOptions.name == null && instanceOptions.dir == null) {
            List<? extends BaseFLNetDeployableInstance> all = bo.list();
            if (all.isEmpty()) {
                InstanceReportHelper.noInstances(bo);
                return 0;
            }
            if (all.size() > 1) {
                InstanceReportHelper.table(composeBO, all);
                ConsoleHelper.blank();
                ConsoleHelper.info("Details of one: " + bo.kind().command("info --name <name>"));
                return 0;
            }
            show(all.getFirst(), bo);
            return 0;
        }
        show(selectionBO.select(bo, instanceOptions, null), bo);
        return 0;
    }

    private void show(BaseFLNetDeployableInstance instance, BaseFLNetDeploymentBO<?> bo) {
        InstanceReportHelper.details(composeBO, instance, bo.nameFlag(instance));
        if (env) {
            ConsoleHelper.blank();
            InstanceReportHelper.env(instance, bo.env(instance));
        }
    }
}

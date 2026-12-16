package bio.cosy.flnet.cli.deploy.instance;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.compose.ComposeBO;
import bio.cosy.flnet.cli.deploy.instance.bo.FLNetDeploymentsBO;
import bio.cosy.flnet.cli.deploy.instance.bo.InstanceSelectionBO;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.InteractionOptions;
import bio.cosy.flnet.cli.helper.Prompter;
import jakarta.inject.Inject;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.ParentCommand;

import java.util.concurrent.Callable;

// a command on one instance: by --name in the client or platform group, by --dir at top level
public abstract class BaseInstanceCommand implements Callable<Integer> {

    // client or platform group; at top level --dir names the deployment
    @ParentCommand
    Object parent;

    @Mixin
    protected InstanceOptions instanceOptions;

    @Mixin
    protected InteractionOptions interaction;

    @Inject
    protected Prompter prompter;

    @Inject
    protected FLNetDeploymentsBO deploymentsBO;

    @Inject
    protected ComposeBO composeBO;

    @Inject
    InstanceSelectionBO selectionBO;

    private BaseFLNetDeployableInstance instance;

    protected BaseFLNetDeployableInstance instance() {
        if (instance == null) {
            prompter.configure(interaction);
            if (parent instanceof DeploymentGroup group) {
                instance = selectionBO.select(deploymentsBO.bo(group.kind()), instanceOptions, prompter);
            } else if (instanceOptions.dir == null) {
                throw CliException.usage("Missing --dir <dir>, the directory of the deployment.");
            } else {
                instance = deploymentsBO.load(instanceOptions.dir.toAbsolutePath().normalize());
            }
        }
        return instance;
    }

    // e.g. 'flnet client up --name a'
    protected String command(String subcommand) {
        return deploymentsBO.bo(instance().getKind()).command(instance(), subcommand);
    }
}

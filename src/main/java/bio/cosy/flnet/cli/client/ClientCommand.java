package bio.cosy.flnet.cli.client;

import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.deploy.instance.DeploymentGroup;
import picocli.CommandLine.Command;

@Command(name = "client",
        description = "Set up and operate a FL-Net Client (a site that contributes data to a network).",
        subcommands = {ClientInitCommand.class, ClientCertsCommand.class})
public class ClientCommand implements DeploymentGroup {

    @Override
    public DeploymentKind kind() {
        return DeploymentKind.CLIENT;
    }
}

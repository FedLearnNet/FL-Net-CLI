package bio.cosy.flnet.cli.platform;

import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.deploy.instance.DeploymentGroup;
import picocli.CommandLine.Command;

@Command(name = "platform",
        description = "Set up and operate a self-deployed FL-Net Platform (the global part of a network).",
        subcommands = PlatformInitCommand.class)
public class PlatformCommand implements DeploymentGroup {

    @Override
    public DeploymentKind kind() {
        return DeploymentKind.PLATFORM;
    }
}

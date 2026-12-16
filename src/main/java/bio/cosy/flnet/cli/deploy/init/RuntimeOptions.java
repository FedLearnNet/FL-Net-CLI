package bio.cosy.flnet.cli.deploy.init;

import bio.cosy.flnet.cli.base.deployment.DeploymentRuntime;
import picocli.CommandLine.Option;

// one of them, picocli rejects a second
public class RuntimeOptions {

    @Option(names = "--runtime", paramLabel = "<runtime>",
            description = "Where the services run: docker (Docker of this machine, default), dind (own Docker daemon in a "
                    + "privileged container) or kubernetes (the same in a privileged pod of the kubectl context). Kept on a re-init.")
    DeploymentRuntime runtime;

    @Option(names = "--dind", description = "Same as --runtime dind.")
    boolean dind;

    @Option(names = "--kubernetes", description = "Same as --runtime kubernetes.")
    boolean kubernetes;

    public DeploymentRuntime requested() {
        return dind ? DeploymentRuntime.DIND : kubernetes ? DeploymentRuntime.KUBERNETES : runtime;
    }
}

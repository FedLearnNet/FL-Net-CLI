package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.runtime.DeploymentBox;
import bio.cosy.flnet.cli.deploy.runtime.DindBox;
import bio.cosy.flnet.cli.deploy.runtime.KubernetesBox;
import bio.cosy.flnet.cli.system.ProcessBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.Optional;

@ApplicationScoped
public class ComposeBoxBO {
    @Inject
    ProcessBO processBO;

    @Inject
    DindBox dindBox;

    @Inject
    KubernetesBox kubernetesBox;

    private String dockerHost;

    /**
     * The box of the instance, none for the Docker runtime and when flnet runs inside the box, e.g. for the Admin Center.
     */
    public Optional<DeploymentBox> getBox(BaseFLNetDeployableInstance instance) {
        DeploymentBox box = switch (instance.getRuntime()) {
            case DOCKER -> null;
            case DIND -> dindBox;
            case KUBERNETES -> kubernetesBox;
        };
        if (box == null || box.hostName(instance).equals(getDockerHost())) {
            return Optional.empty();
        }
        return Optional.of(box);
    }

    private String getDockerHost() {
        if (dockerHost == null) {
            dockerHost = processBO.probe("docker", "info", "--format", "{{.Name}}").orElse("");
        }
        return dockerHost;
    }
}

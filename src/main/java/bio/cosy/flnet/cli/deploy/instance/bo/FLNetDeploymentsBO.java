package bio.cosy.flnet.cli.deploy.instance.bo;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.base.env.CommonEnv;
import bio.cosy.flnet.cli.client.FLNetClientDeploymentBO;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.platform.FLNetPlatformDeploymentBO;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

@ApplicationScoped
public class FLNetDeploymentsBO {

    @Inject
    FileBO fileBO;

    @Inject
    FLNetClientDeploymentBO clientBO;

    @Inject
    FLNetPlatformDeploymentBO platformBO;

    public BaseFLNetDeploymentBO<? extends BaseFLNetDeployableInstance> bo(DeploymentKind kind) {
        return kind == DeploymentKind.CLIENT ? clientBO : platformBO;
    }


    public BaseFLNetDeployableInstance load(Path directory) {
        return bo(kindOf(directory)).loadInitialized(directory);
    }

    public DeploymentKind kindOf(Path directory) {
        String kind = fileBO.readEnv(directory.resolve(".env")).get(CommonEnv.FLNET_DEPLOYMENT_KIND.key());
        return Arrays.stream(DeploymentKind.values()).filter(value -> value.bundle().equals(kind)).findFirst()
                .orElseThrow(() -> new CliException("No " + CommonEnv.FLNET_DEPLOYMENT_KIND.key() + " in " + directory.resolve(".env")
                        + ". Run 'flnet <client|platform> init --dir " + directory + "' once with this flnet.", CliException.ENVIRONMENT));
    }

    public List<BaseFLNetDeployableInstance> listAll() {
        return Stream.concat(platformBO.list().stream(), clientBO.list().stream())
                .toList();
    }

    public Path home() {
        return clientBO.home();
    }
}

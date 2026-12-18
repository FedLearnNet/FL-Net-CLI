package bio.cosy.flnet.cli.deploy.instance.bo;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Path;

/**
 * The entries of the instances folder ($FLNET_HOME/&lt;kind&gt;s/&lt;name&gt;): the deployment itself, or a link to one
 * elsewhere, e.g. set up with --dir, so that 'list' and --name find it.
 */
@ApplicationScoped
public class InstanceLinkBO {

    @Inject
    FileBO fileBO;

    public void register(BaseFLNetDeploymentBO<?> bo, BaseFLNetDeployableInstance instance) {
        Path link = bo.instancesDir().resolve(instance.getName());
        if (instance.getDirectory().equals(link) || isLinkTo(link, instance)) {
            return;
        }
        if (fileBO.exists(link)) {
            throw CliException.usage(link + " already exists; choose another --name.");
        }
        try {
            fileBO.createSymbolicLink(link, instance.getDirectory());
        } catch (CliException e) {
            ConsoleHelper.warn(e.getMessage() + "; use --dir to manage this " + bo.kind().bundle() + ".");
        }
    }

    // the deployment directory with its link
    public void delete(BaseFLNetDeploymentBO<?> bo, BaseFLNetDeployableInstance instance) {
        Path link = bo.instancesDir().resolve(instance.getName());
        if (fileBO.isSymbolicLink(link) && isLinkTo(link, instance)) {
            fileBO.delete(link);
        }
        fileBO.delete(instance.getDirectory());
    }

    private boolean isLinkTo(Path link, BaseFLNetDeployableInstance instance) {
        return fileBO.isDirectory(link) && fileBO.realPath(link).equals(fileBO.realPath(instance.getDirectory()));
    }
}

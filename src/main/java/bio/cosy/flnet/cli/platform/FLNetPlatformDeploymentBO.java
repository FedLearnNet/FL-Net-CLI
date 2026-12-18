package bio.cosy.flnet.cli.platform;

import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.base.deployment.FLNetPlatformDeployment;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.deploy.instance.bo.BaseFLNetDeploymentBO;
import bio.cosy.flnet.cli.helper.WebAddress;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayList;
import java.util.List;

@ApplicationScoped
public class FLNetPlatformDeploymentBO extends BaseFLNetDeploymentBO<FLNetPlatformDeployment> {

    @Override
    public DeploymentKind kind() {
        return DeploymentKind.PLATFORM;
    }

    @Override
    public FLNetCliConfig.PlatformSettings settings() {
        return config.platform();
    }

    @Override
    protected FLNetPlatformDeployment create() {
        FLNetPlatformDeployment platform = new FLNetPlatformDeployment();
        platform.setDomain(WebAddress.parse(config.platform().domain()));
        platform.setBindIp(config.platform().bindIp());
        platform.setNginxPort(config.platform().port());
        platform.setRelayPort(config.platform().relayPort());
        platform.setFlowerPort(config.platform().flowerPort());
        platform.setMinClients(config.platform().minClients());
        platform.setSslEnabled(true);
        return platform;
    }


    public void applyDomain(FLNetPlatformDeployment platform, WebAddress domain) {
        platform.setDomain(domain);
        if (platform.isLocalOnly()) {
            platform.setBindIp(FLNetPlatformDeployment.LOCALHOST);
        }
        platform.setFrontendImage(networkBO.platformFrontendImage(domain.toString(), platform.getImageTag()));
        // the platform nginx serves the tool registry under /v2/ of its own domain
        platform.setToolRegistry(config.images().toolRegistry().orElse(domain.hostWithPort()));
    }

    public List<String> nextSteps(FLNetPlatformDeployment platform) {
        List<String> lines = new ArrayList<>();
        lines.add("Start the platform:");
        lines.add("  flnet platform up" + nameFlag(platform));
        lines.add("Keycloak admin credentials: " + platform.getSecretsDirectory().resolve(FLNetPlatformDeployment.KEYCLOAK_SECRETS)
                + " (change the password after first login).");
        lines.add("Create an account in the platform Keycloak for every client.");
        lines.add(smtpStatus(platform));
        if (platform.isSslEnabled()) {
            lines.add("After renewing the certificate, reload nginx: docker compose exec reverse-proxy-encrypted nginx -s reload");
        }
        if (platform.isBehindReverseProxy()) {
            lines.add("nginx only listens on localhost: configure your reverse proxy to forward the domain to it"
                    + (platform.isSslEnabled() ? " via HTTPS, using the same certificate." : "."));
        }
        lines.add("Guide: " + config.documentationUrl() + "/docs/deployment/self-deployment-guide");
        return lines;
    }
}

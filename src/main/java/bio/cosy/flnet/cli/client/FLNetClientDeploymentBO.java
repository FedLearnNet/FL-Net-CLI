package bio.cosy.flnet.cli.client;

import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.base.deployment.FLNetClientDeployment;
import bio.cosy.flnet.cli.base.deployment.SslSource;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.deploy.instance.bo.BaseFLNetDeploymentBO;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.WebAddress;
import bio.cosy.flnet.cli.network.FLNetNetwork;
import bio.cosy.flnet.cli.network.FLNetNetworkBO;
import jakarta.enterprise.context.ApplicationScoped;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@ApplicationScoped
public class FLNetClientDeploymentBO extends BaseFLNetDeploymentBO<FLNetClientDeployment> {

    public static final String SELF_SIGNED_ANCHOR = "self-signed-certificates";

    private static final Pattern SERVER_NAME = Pattern.compile("^(\\s*server_name\\s+).*?;\\s*$", Pattern.MULTILINE);

    @Override
    public DeploymentKind kind() {
        return DeploymentKind.CLIENT;
    }

    @Override
    public FLNetCliConfig.ClientSettings settings() {
        return config.client();
    }

    @Override
    protected FLNetClientDeployment create() {
        FLNetClientDeployment client = new FLNetClientDeployment();
        client.setKeycloakRealmPath(config.keycloakRealmPath());
        client.setPort(config.client().port());
        client.setPlatformRelayPort(config.client().customRelayPort());
        client.setQueryRetryTime(config.client().permission().queryRetryTime());
        client.setQuerySampleThreshold(config.client().permission().querySampleThreshold());
        client.setNetworkKey(config.client().defaultNetwork());
        return client;
    }

    @Override
    protected void afterLoad(FLNetClientDeployment client) {
        client.setNetworkKey(client.getPlatformAddress() == null ? FLNetNetworkBO.CUSTOM
                : networkBO.byPlatformUrl(client.getPlatformAddress().toString()).map(FLNetNetwork::getKey).orElse(FLNetNetworkBO.CUSTOM));
    }

    public boolean isInstalled(FLNetClientDeployment client) {
        return client.isInitialized() && client.getSecretFileNames().stream()
                .allMatch(file -> fileBO.exists(client.getSecretsDirectory().resolve(file)));
    }

    public boolean hasSelfSignedCertificate(FLNetClientDeployment client) {
        return fileBO.exists(client.getSelfSignedCertificate());
    }

    // self-signed chosen, but 'flnet client certs' has not run yet
    public boolean isCertificateMissing(FLNetClientDeployment client) {
        return client.getSslSource() == SslSource.SELF_SIGNED && !hasSelfSignedCertificate(client);
    }


    public void applyNetwork(FLNetClientDeployment client, FLNetNetwork network) {
        client.setNetworkKey(network.getKey());
        client.setPlatformAddress(WebAddress.parse(network.getPlatformUrl()));
        client.setPlatformRelayPort(network.getRelayPort());
        client.setFrontendImage(networkBO.clientFrontendImage(network.getPlatformUrl(), client.getImageTag()));
        applyToolRegistry(client);
    }

    public void applyCustomPlatform(FLNetClientDeployment client, WebAddress platform, int relayPort) {
        client.setNetworkKey(FLNetNetworkBO.CUSTOM);
        client.setPlatformAddress(platform);
        client.setPlatformRelayPort(relayPort);
        if (networkBO.byPlatformUrl(platform.toString()).isPresent() || client.getFrontendImage() == null) {
            client.setFrontendImage(networkBO.clientFrontendImage(platform.toString(), client.getImageTag()));
        }
        applyToolRegistry(client);
    }

    private void applyToolRegistry(FLNetClientDeployment client) {
        // tools are pulled from the registry of the platform the client joins
        client.setToolRegistry(config.images().toolRegistry().orElse(client.getPlatformAddress().hostWithPort()));
    }


    @Override
    protected void afterSave(FLNetClientDeployment client) {
        patchNginxServerName(client);
    }

    void patchNginxServerName(FLNetClientDeployment client) {
        Path nginx = client.getNginxConf();
        String content = fileBO.read(nginx);
        Matcher matcher = SERVER_NAME.matcher(content);
        if (!matcher.find()) {
            ConsoleHelper.warn("No server_name directive found in " + nginx + "; nginx may not use the correct hostname.");
            return;
        }
        fileBO.write(nginx, content.substring(0, matcher.start()) + matcher.group(1) + client.getServerName() + ";"
                + content.substring(matcher.end()));
    }


    public String guideUrl(String anchor) {
        String url = config.documentationUrl() + "/docs/deployment/deploy-client";
        return anchor == null ? url : url + "#" + anchor;
    }

    public List<String> nextSteps(FLNetClientDeployment client, ClientInitMode mode) {
        String flag = nameFlag(client);
        List<String> lines = new ArrayList<>();
        if (isCertificateMissing(client)) {
            lines.add("Create the self-signed certificate first:");
            lines.add("  flnet client certs" + flag);
            lines.add("Also comment out the HSTS header in nginx_conf_HTTPS.conf (or disable HSTS for the domain in your browser),");
            lines.add("otherwise browsers refuse self-signed certificates. Details:");
            lines.add(guideUrl(SELF_SIGNED_ANCHOR));
        }
        WebAddress domain = client.getDomain();
        if (domain != null && domain.isHttps() && domain.isIpAddress()) {
            lines.add("You use HTTPS with an IP address: nginx cannot select the server block by IP. In nginx.conf remove the");
            lines.add("server block with 'listen 443 ssl default_server;' and in nginx_conf_HTTPS.conf change 'listen 443 ssl;'");
            lines.add("to 'listen 443 ssl default_server;'.");
        }
        switch (mode) {
            case CLEAN -> {
                lines.add("Secrets changed, so the old data is incompatible. Wipe it and start (deletes ALL data):");
                lines.add("  flnet client down --volumes" + flag);
                lines.add("  flnet client up" + flag);
            }
            case RECONFIGURE -> {
                lines.add("Apply the new configuration (data and secrets are preserved, do NOT use 'down --volumes'):");
                lines.add("  flnet client up" + flag);
            }
            case FRESH -> {
                lines.add("Start the client:");
                lines.add("  flnet client up" + flag);
                lines.add("Then open " + client.getDeployedOnAddress() + " and follow the first-login steps:");
                lines.add(guideUrl(null));
                lines.add("Keycloak admin credentials: " + client.getSecretsDirectory().resolve(FLNetClientDeployment.KEYCLOAK_SECRETS));
            }
        }
        if (client.getSmtp().isEnabled()) {
            lines.add(smtpStatus(client));
        }
        return lines;
    }

    public Path saveInstructions(FLNetClientDeployment client, List<String> lines) {
        Path file = client.resolve("client_startup_instructions.txt");
        try {
            fileBO.write(file, String.join("\n", lines) + "\n");
            return file;
        } catch (CliException e) {
            ConsoleHelper.warn("Could not save the instructions to " + file + ": " + e.getMessage());
            return null;
        }
    }
}

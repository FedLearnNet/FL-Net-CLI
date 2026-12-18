package bio.cosy.flnet.cli.platform;

import bio.cosy.flnet.cli.base.deployment.FLNetPlatformDeployment;
import bio.cosy.flnet.cli.deploy.init.BaseQuestionnaire;
import bio.cosy.flnet.cli.deploy.init.PortPlanner;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.WebAddress;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class PlatformQuestionnaire extends BaseQuestionnaire {

    @Inject
    FLNetPlatformDeploymentBO platformBO;

    public void ask(PlatformConfig given, FLNetPlatformDeployment platform) {
        if (platform.isInitialized()) {
            ConsoleHelper.info("Existing configuration found: previous answers are used as defaults, secrets are kept.");
        }
        domain(given, platform);
        network(given, platform, platformBO.portPlanner(platform));
        certificate(given, platform);
        learning(given, platform);
        embedding(given, platform);
        email(given, platform);
    }

    private void domain(PlatformConfig given, FLNetPlatformDeployment platform) {
        section("1. Domain",
                "Clients connect to the platform over the network, so a real domain with HTTPS is required for",
                "production. Traffic for the domain must reach the platform nginx, directly or via your reverse proxy.");
        platformBO.applyDomain(platform, WebAddress.parse(prompter.text("--domain", given.getDomain(), "Domain incl. protocol",
                platform.getDomain().toString(), WebAddress::validate)));
    }

    private void network(PlatformConfig given, FLNetPlatformDeployment platform, PortPlanner ports) {
        section("2. Network");
        if (platform.isLocalOnly()) {
            ConsoleHelper.info("The domain is localhost, so nginx binds to 127.0.0.1 only.");
        } else {
            ConsoleHelper.info("Use 127.0.0.1 if a reverse proxy on this machine forwards the traffic, 0.0.0.0 to expose nginx directly.");
            platform.setBindIp(prompter.text("--bind-ip", given.getBindIp(), "IP address the platform nginx binds to",
                    platform.getBindIp(), prompter.rule(platform, "bindIp")));
        }
        platform.setNginxPort(port(ports, platform, "nginxPort", "--port", given.getPort(), "Port of the platform nginx",
                platform.getNginxPort(), config.platform().port()));
        ports.claim(platform.getNginxPort(), "the platform nginx");
        ConsoleHelper.info("The relay server (federated learning traffic, TCP with its own encryption) is not routed through nginx.");
        ConsoleHelper.info("Its port is bound on 0.0.0.0 and MUST be reachable by all clients.");
        platform.setRelayPort(port(ports, platform, "relayPort", "--relay-port", given.getRelayPort(), "TCP port of the relay server",
                platform.getRelayPort(), config.platform().relayPort()));
        ports.claim(platform.getRelayPort(), "the relay server");
        ConsoleHelper.info("Trainings with a Flower tool skip the relay: clients connect directly to a Flower SuperLink");
        ConsoleHelper.info("on the platform. Its port is published on 0.0.0.0 only while such a training runs, one at a time,");
        ConsoleHelper.info("and MUST be reachable by all clients, without a proxy that terminates TLS.");
        platform.setFlowerPort(port(ports, platform, "flowerPort", "--flower-port", given.getFlowerPort(), "TCP port of the relay's Flower proxy",
                platform.getFlowerPort(), config.platform().flowerPort()));
    }

    private void certificate(PlatformConfig given, FLNetPlatformDeployment platform) {
        section("3. SSL certificate",
                "The federated communication channel uses TLS with a CA-signed certificate, so it is required",
                "even if a reverse proxy terminates HTTPS in front of the platform.");
        platform.setSslCertificate(file("--ssl-cert", given.getSslCert(), "Path to the certificate chain (fullchain.pem)",
                platform.getSslCertificate(), false));
        platform.setSslPrivateKey(file("--ssl-key", given.getSslKey(), "Path to the private key (privkey.pem)",
                platform.getSslPrivateKey(), false));
        if (platform.isBehindReverseProxy()) {
            ConsoleHelper.info("Answer no if an external reverse proxy terminates SSL and forwards to the platform nginx.");
            platform.setSslEnabled(prompter.confirm("--nginx-ssl", given.getNginxSsl(), "Use the certificate in the platform nginx?",
                    platform.isSslEnabled()));
            return;
        }
        if (Boolean.FALSE.equals(given.getNginxSsl())) {
            throw CliException.usage("--no-nginx-ssl is only supported when nginx binds to 127.0.0.1 behind a reverse proxy.");
        }
        ConsoleHelper.info("nginx is exposed on " + platform.getBindIp() + ", so it terminates SSL with this certificate.");
        platform.setSslEnabled(true);
    }

    private void learning(PlatformConfig given, FLNetPlatformDeployment platform) {
        section("4. Learning and access");
        platform.setMinClients(prompter.integer("--min-clients", given.getMinClients(), "Minimum number of clients to start a learning",
                platform.getMinClients(), prompter.rule(platform, "minClients")));
        if (platform.isBelowRecommendedMinClients()) {
            ConsoleHelper.warn("Fewer than " + FLNetPlatformDeployment.RECOMMENDED_MIN_CLIENTS + " clients weakens or disables privacy techniques like SMPC.");
            prompter.requireConfirmation("Continue with a minimum of " + platform.getMinClients() + " clients?");
        }
        ConsoleHelper.info("This lets a project choose to run its FL aggregator on the platform itself, instead of");
        ConsoleHelper.info("always picking a random client - useful when no client should be trusted with that role.");
        platform.setPlatformAggregatorEnabled(prompter.confirm("--platform-aggregator", given.getPlatformAggregatorEnabled(),
                "Allow the platform to run the FL aggregator for projects that choose to?", platform.isPlatformAggregatorEnabled()));
    }

    private void embedding(PlatformConfig given, FLNetPlatformDeployment platform) {
        section("5. Ontology embeddings (SapBERT)",
                "SapBERT embeddings enable the semantic (RAG) search over ontologies in the data modeler.",
                "The model is not shipped with FL-Net: you need a folder with "
                        + String.join(" and ", FLNetPlatformDeployment.SAPBERT_FILES) + ".",
                "Without it only the list search is available.");
        platform.setSapbertEnabled(prompter.confirm("--sapbert", given.getSapbertEnabled(),
                "Use SapBERT embeddings for ontology search?", platform.isSapbertEnabled()));
        if (platform.isSapbertEnabled()) {
            platform.setSapbertDir(directory("--sapbert-dir", given.getSapbertDir(),
                    "Folder containing " + String.join(" and ", FLNetPlatformDeployment.SAPBERT_FILES),
                    platform.getSapbertDir(), FLNetPlatformDeployment.SAPBERT_FILES));
        }
    }

    private void email(PlatformConfig given, FLNetPlatformDeployment platform) {
        section("6. Email (SMTP)",
                "Keycloak sends email verification and password reset mails to the platform users.",
                "Without an SMTP server users can't verify their email address or reset their password.");
        smtp(given, platform.getSmtp(), platform.getDomain() == null ? null : platform.getDomain().host(),
                "Configure an SMTP server for Keycloak mails?");
    }
}

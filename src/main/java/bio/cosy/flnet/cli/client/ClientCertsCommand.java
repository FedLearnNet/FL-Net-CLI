package bio.cosy.flnet.cli.client;

import bio.cosy.flnet.cli.base.deployment.FLNetClientDeployment;
import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

@Command(name = "certs",
        description = {
                "Create a self-signed certificate for a client configured with '--ssl self-signed'.",
                "Defaults are taken from the client's domain. Requires openssl."
        },
        footer = {"", "Example:", "  flnet client certs --no-input --dns flnet.internal --ip 10.0.0.5 --days 730"})
public class ClientCertsCommand extends BaseInstanceCommand {

    @Mixin
    CertificateConfig given;

    @Option(names = "--force", description = "Overwrite an existing certificate.")
    boolean force;

    @Inject
    FLNetClientDeploymentBO clientBO;

    @Inject
    ClientCertificateBO certificateBO;

    @Inject
    CertificateQuestionnaire questionnaire;

    @Override
    public Integer call() {
        FLNetClientDeployment client = (FLNetClientDeployment) instance();
        certificateBO.requireOpenssl();
        if (clientBO.hasSelfSignedCertificate(client) && !force) {
            ConsoleHelper.warn("A certificate already exists: " + client.getSelfSignedCertificate());
            prompter.requireConfirmation("Replace it?");
        }
        questionnaire.ask(given, client);
        certificateBO.create(client, given);

        ConsoleHelper.info("Inspect it with:");
        ConsoleHelper.command("openssl x509 -in " + client.getSelfSignedCertificate() + " -text -noout");
        ConsoleHelper.info("If the client is running, reload nginx with 'docker compose exec reverse-proxy-encrypted nginx -s reload', otherwise:");
        ConsoleHelper.command("flnet client up" + clientBO.nameFlag(client));
        return 0;
    }
}

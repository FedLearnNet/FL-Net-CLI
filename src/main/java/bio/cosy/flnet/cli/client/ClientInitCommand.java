package bio.cosy.flnet.cli.client;

import bio.cosy.flnet.cli.base.deployment.FLNetClientDeployment;
import bio.cosy.flnet.cli.deploy.init.BaseInitCommand;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;

import java.nio.file.Path;
import java.util.List;

@Command(name = "init",
        description = {
                "Create or reconfigure a FL-Net Client deployment directory.",
                "Asks for every setting that is not given as a flag. Re-running it reconfigures an existing client.",
                "Several clients can run on one machine: give each a --name, ports are chosen to not collide."
        },
        footer = {
                "",
                "Examples:",
                "  flnet client init",
                "  flnet client init --no-input --network flnet --platform-username alice \\",
                "      --platform-password-file ./password.txt --listen localhost --port 8250",
                "  FLNET_PLATFORM_PASSWORD=... flnet client init --no-input --network custom \\",
                "      --platform-url https://fl.example.org --platform-relay-port 9150 --platform-username site-a",
                "  flnet client init --domain https://flnet.internal --ssl self-signed --ip 10.0.0.5 --days 730"
        })
public class ClientInitCommand extends BaseInitCommand<FLNetClientDeployment, ClientConfig> {

    @Mixin
    ClientConfig given;

    @Inject
    ClientQuestionnaire questionnaire;

    @Inject
    FLNetClientDeploymentBO clientBO;

    @Inject
    ClientCertificateBO certificateBO;

    private ClientInitMode mode;

    @Override
    protected FLNetClientDeploymentBO bo() {
        return clientBO;
    }

    @Override
    protected ClientConfig given() {
        return given;
    }

    @Override
    protected void ask(FLNetClientDeployment client) {
        mode = questionnaire.mode(given, client);
        questionnaire.ask(given, client, mode);
    }

    // the certificate is created once the files are written
    @Override
    protected List<String> nextSteps(FLNetClientDeployment client) {
        if (given.getCreateCertificate()) {
            certificateBO.create(client, given.getCertificate());
        }
        return clientBO.nextSteps(client, mode);
    }

    @Override
    protected void finish(FLNetClientDeployment client, List<String> nextSteps) {
        Path saved = clientBO.saveInstructions(client, nextSteps);
        if (saved != null) {
            ConsoleHelper.info("(Saved to " + saved + ")");
        }
        if (clientBO.isCertificateMissing(client)) {
            ConsoleHelper.warn("You chose self-signed SSL, but the certificate " + client.getSelfSignedCertificate()
                    + " does not exist yet. The client will NOT start until you create it with: "
                    + clientBO.command(client, "certs") + "\nSee " + clientBO.guideUrl(FLNetClientDeploymentBO.SELF_SIGNED_ANCHOR));
        }
    }
}

package bio.cosy.flnet.cli.platform;

import bio.cosy.flnet.cli.base.deployment.FLNetPlatformDeployment;
import bio.cosy.flnet.cli.deploy.init.BaseInitCommand;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;

import java.util.List;

@Command(name = "init",
        description = {
                "Create or reconfigure a FL-Net Platform deployment directory.",
                "Asks for every setting that is not given as a flag. Existing secrets are kept.",
                "Several platforms can run on one machine: give each a --name, ports are chosen to not collide."
        },
        footer = {
                "",
                "Examples:",
                "  flnet platform init",
                "  flnet platform init --no-input --domain https://fl.example.org \\",
                "      --ssl-cert /etc/letsencrypt/live/fl.example.org/fullchain.pem \\",
                "      --ssl-key /etc/letsencrypt/live/fl.example.org/privkey.pem"
        })
public class PlatformInitCommand extends BaseInitCommand<FLNetPlatformDeployment, PlatformConfig> {

    @Mixin
    PlatformConfig given;

    @Inject
    PlatformQuestionnaire questionnaire;

    @Inject
    FLNetPlatformDeploymentBO platformBO;

    @Override
    protected FLNetPlatformDeploymentBO bo() {
        return platformBO;
    }

    @Override
    protected PlatformConfig given() {
        return given;
    }

    @Override
    protected void ask(FLNetPlatformDeployment platform) {
        questionnaire.ask(given, platform);
    }

    @Override
    protected List<String> nextSteps(FLNetPlatformDeployment platform) {
        return platformBO.nextSteps(platform);
    }
}

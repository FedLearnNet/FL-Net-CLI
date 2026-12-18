package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.deploy.instance.BaseInstanceCommand;
import bio.cosy.flnet.cli.deploy.instance.helper.InstanceReportHelper;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "compose",
        description = {
                "Generate one standalone docker compose file for this deployment (e.g. for Portainer).",
                "Resolves profiles, paths and all values from .env and env/*.env (including secrets)."
        },
        footer = {
                "",
                "Examples:",
                "  flnet client compose",
                "  flnet platform compose -o stack.yml",
                "  flnet client compose -o - --keep-variables > shareable.yml"
        })
public class ComposeCommand extends BaseInstanceCommand {

    @Option(names = {"-o", "--output"}, paramLabel = "<file>",
            description = "Target file, or '-' for stdout. Default: <dir>/${bundle:flnet.compose.generated-file}.")
    String output;

    @Option(names = "--keep-variables",
            description = "Keep $${VAR} references and env_file entries instead of inlining values; the file then contains no secrets.")
    boolean keepVariables;

    @Override
    public Integer call() {
        InstanceReportHelper.printExport(composeBO, instance(), output, keepVariables);
        return 0;
    }
}

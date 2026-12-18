package bio.cosy.flnet.cli.tool;

import bio.cosy.flnet.cli.base.tool.CommunicationEngine;
import bio.cosy.flnet.cli.base.tool.FLNetTool;
import bio.cosy.flnet.cli.base.tool.ToolType;
import bio.cosy.flnet.cli.helper.*;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

@Command(name = "create",
        description = "Create a new FL-Net tool project (Python, pyfedappwrap) from a template.",
        footer = {
                "",
                "Tool types: " + "analysis, pre-processing, post-processing, evaluation, self-learned, data-transformation, extractor, export",
                "",
                "Examples:",
                "  flnet tool create \"Random Forest\"",
                "  flnet tool create my-cleaner --type pre-processing --no-input",
                "  flnet tool create fed-mean --type analysis --federated --app-id 42",
                "  flnet tool create fed-flower --type analysis --federated --communication-engine flower"
        })
public class ToolCreateCommand implements Callable<Integer> {

    @Parameters(index = "0", arity = "0..1", paramLabel = "<name>", description = "Name of the tool, e.g. \"Random Forest\".")
    String name;

    @Option(names = {"-t", "--type"}, paramLabel = "<type>", description = "Tool type (see below). Default: analysis.")
    String type;

    @Option(names = "--federated", negatable = true, description = "Generate a federated tool (client app + aggregator). Analysis tools only.")
    Boolean federated;

    @Option(names = {"-e", "--communication-engine"}, paramLabel = "<engine>",
            description = "Federated communication engine: fl-net or flower. Requires --federated. Default: fl-net.")
    String communicationEngine;

    @Option(names = {"-o", "--output"}, paramLabel = "<dir>", description = "Target directory. Default: ./<slug>.")
    Path output;

    @Option(names = "--description", paramLabel = "<text>", description = "Short description for app.yml.")
    String description;

    @Option(names = "--source-url", paramLabel = "<url>", description = "Repository URL for app.yml.")
    String sourceUrl;

    @Option(names = "--app-id", paramLabel = "<id>", defaultValue = "${bundle:flnet.tool.app-id}",
            description = "Id of the tool on the platform (tool detail page). Default: ${DEFAULT-VALUE}.")
    String appId;

    @Option(names = "--platform", paramLabel = "<url>", defaultValue = "${bundle:flnet.tool.platform-url}",
            description = "Platform the tool is developed against (.env URLs). Default: ${DEFAULT-VALUE}.")
    String platform;

    @Option(names = "--config-sync", negatable = true, defaultValue = "${bundle:flnet.tool.env.config-sync}",
            description = "Sync app.yml with the platform on startup. Default: ${DEFAULT-VALUE}.")
    boolean configSync;

    @Option(names = "--trace-performance", negatable = true, defaultValue = "${bundle:flnet.tool.env.trace-performance}",
            description = "Report CPU/memory usage. Default: ${DEFAULT-VALUE}.")
    boolean tracePerformance;

    @Option(names = "--project-startup", negatable = true, defaultValue = "${bundle:flnet.tool.env.project-startup}",
            description = "Set up the project on the platform at startup. Default: ${DEFAULT-VALUE}.")
    boolean projectStartup;

    @Option(names = "--prio-local-config", negatable = true, defaultValue = "${bundle:flnet.tool.env.prio-local-config}",
            description = "Prefer the local app.yml over the platform configuration. Default: ${DEFAULT-VALUE}.")
    boolean prioLocalConfig;

    @Option(names = "--send-console-logs", negatable = true, defaultValue = "${bundle:flnet.tool.env.send-console-logs}",
            description = "Forward console output to the platform. Default: ${DEFAULT-VALUE}.")
    boolean sendConsoleLogs;

    @Option(names = "--sdk-version", paramLabel = "<version>", defaultValue = "${bundle:flnet.tool.sdk-version}",
            description = "FL-Net-Python-Tool-API version for requirements.txt. Default: ${DEFAULT-VALUE}.")
    String sdkVersion;

    @Option(names = "--base-image", paramLabel = "<image>", defaultValue = "${bundle:flnet.tool.base-image}",
            description = "Base image of the Dockerfile. Default: ${DEFAULT-VALUE}.")
    String baseImage;

    @Option(names = "--force", description = "Write into an existing, non-empty directory (overwrites generated files).")
    boolean force;

    @Mixin
    InteractionOptions interaction;

    @Inject
    Prompter prompter;

    @Inject
    FLNetToolBO toolBO;

    @Override
    public Integer call() {
        prompter.configure(interaction);

        FLNetTool tool = setAppParams();
        toolBO.generate(tool, force);

        ConsoleHelper.success("Created " + tool.getToolType().cliName()
                + (tool.isFederated() ? " (federated, " + tool.getCommunicationEngine().cliName() + ")" : "") + " tool '"
                + tool.getName() + "' in " + tool.getDirectory());
        ConsoleHelper.info("Next steps:");
        Path relative = Path.of("").toAbsolutePath().relativize(tool.getDirectory());
        ConsoleHelper.command("cd " + (relative.toString().isEmpty() ? "." : relative));
        ConsoleHelper.command("python3 -m venv .venv && source .venv/bin/activate");
        ConsoleHelper.command("pip install -r requirements.txt");
        if (toolBO.needsAppId(tool)) {
            ConsoleHelper.info("Set APP_ID in .env to the id of your tool on the platform, then run:");
        }
        ConsoleHelper.command("python main.py");
        return 0;
    }

    private FLNetTool setAppParams() {
        FLNetTool tool = toolBO.create(prompter.text("<name>", name, "Tool name", null, PromptValidator.NOT_EMPTY));
        try {
            ToolType toolType;
            if (type == null) {
                toolType = prompter.choice("--type", null, "Tool type", List.of(ToolType.values()), ToolType::cliName, ToolType.ANALYSIS);
            } else {
                toolType = ToolType.fromCli(type);
            }
            tool.setToolType(toolType);
        } catch (IllegalArgumentException e) {
            throw CliException.usage(e.getMessage());
        }
        if (Boolean.TRUE.equals(federated) && !tool.getToolType().supportsFederated()) {
            throw CliException.usage("--federated is only supported for analysis tools.");
        }
        tool.setFederated(tool.getToolType().supportsFederated()
                && prompter.confirm("--federated", federated, "Federated learning (client app + aggregator)?", false));
        if (tool.isFederated()) {
            try {
                tool.setCommunicationEngine(communicationEngine != null ? CommunicationEngine.fromCli(communicationEngine)
                        : prompter.choice("--communication-engine", null, "Communication engine",
                                List.of(CommunicationEngine.values()), CommunicationEngine::cliName, CommunicationEngine.FL_NET));
            } catch (IllegalArgumentException e) {
                throw CliException.usage(e.getMessage());
            }
        } else if (communicationEngine != null) {
            throw CliException.usage("--communication-engine requires --federated.");
        }
        tool.setDescription(prompter.text("--description", description, "Short description",
                "An FL-Net " + tool.getToolType().cliName() + " tool", PromptValidator.ANY));
        tool.setSourceUrl(sourceUrl);
        try {
            tool.setPlatformAddress(WebAddress.parse(platform));
        } catch (IllegalArgumentException e) {
            throw CliException.usage("Invalid value for --platform: " + e.getMessage());
        }
        tool.setAppId(appId);
        tool.setConfigSync(configSync);
        tool.setTracePerformance(tracePerformance);
        tool.setProjectStartup(projectStartup);
        tool.setPrioLocalConfig(prioLocalConfig);
        tool.setSendConsoleLogs(sendConsoleLogs);
        tool.setSdkVersion(sdkVersion);
        tool.setBaseImage(baseImage);
        tool.setDirectory(output != null ? output : Path.of(tool.getSlug()));
        return tool;
    }
}

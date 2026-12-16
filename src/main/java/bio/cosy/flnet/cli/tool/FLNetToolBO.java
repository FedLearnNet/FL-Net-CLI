package bio.cosy.flnet.cli.tool;

import bio.cosy.flnet.cli.base.tool.FLNetTool;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.system.FileBO;
import io.quarkus.qute.Engine;
import io.quarkus.qute.Template;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.Validator;

import java.nio.file.Path;

@ApplicationScoped
public class FLNetToolBO {

    @Inject
    FileBO fileBO;

    @Inject
    FLNetCliConfig config;

    @Inject
    Engine qute;

    @Inject
    Validator validator;

    public FLNetTool create(String name) {
        FLNetTool tool = new FLNetTool();
        tool.setName(name);
        tool.setKeycloakRealmPath(config.keycloakRealmPath());
        return tool;
    }

    public boolean needsAppId(FLNetTool tool) {
        return !tool.isLinkedToPlatform(config.tool().appId());
    }

    public void generate(FLNetTool tool, boolean force) {
        tool.requireValid(validator);
        checkTarget(tool.getDirectory(), force);
        render(tool, "README.md", "README.md");
        render(tool, "main.py", "main.py");
        render(tool, tool.getToolType().appTemplate(), "app.py");
        if (tool.hasConfigModule()) {
            render(tool, "config.py", "config.py");
        }
        if (tool.isFederated()) {
            render(tool, "aggregator.py", "aggregator.py");
        }
        render(tool, "app.yml", "app.yml");
        render(tool, "env", ".env");
        render(tool, "requirements.txt", "requirements.txt");
        render(tool, "Dockerfile", "Dockerfile");
        render(tool, "gitignore", ".gitignore");
        if (tool.hasInputs()) {
            render(tool, "input.csv", "data/input.csv");
        } else {
            fileBO.write(tool.resolve("data/.gitkeep"), "");
        }
    }

    private void checkTarget(Path target, boolean force) {
        if (!fileBO.exists(target)) {
            return;
        }
        if (!fileBO.isDirectory(target)) {
            throw CliException.usage(target + " exists and is not a directory.");
        }
        if (!fileBO.list(target).isEmpty() && !force) {
            throw CliException.usage(target + " is not empty. Choose another --output or pass --force to overwrite generated files.");
        }
    }

    private void render(FLNetTool tool, String template, String file) {
        Template t = qute.getTemplate("tool/" + template);
        if (t == null) {
            throw new IllegalStateException("Template tool/" + template + " is missing, the CLI was built incorrectly.");
        }
        fileBO.write(tool.resolve(file), t.data("tool", tool).render());
    }
}

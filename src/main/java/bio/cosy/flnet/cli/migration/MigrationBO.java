package bio.cosy.flnet.cli.migration;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.deploy.compose.ComposeBO;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.Prompter;
import bio.cosy.flnet.cli.helper.ReleaseVersion;
import bio.cosy.flnet.cli.migration.keycloak.KeycloakMigrationBO;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Steps from src/main/resources/migrations/&lt;version&gt;/steps.json between the release a deployment has (FLNET_VERSION)
 * and the one of this flnet, plus the Keycloak realm. Each step is asked for; file steps run before the services start,
 * the others after.
 */
@ApplicationScoped
public class MigrationBO {

    @Inject
    FileBO fileBO;

    @Inject
    MigrationCatalog migrationCatalog;

    @Inject
    ComposeBO composeBO;

    @Inject
    KeycloakMigrationBO keycloakMigrationBO;

    @Inject
    Prompter prompter;

    public List<MigrationStep> plan(DeploymentKind kind, ReleaseVersion from, ReleaseVersion to, boolean keycloak) {
        List<MigrationStep> steps = new ArrayList<>(migrationCatalog.select(kind, from, to));
        if (keycloak) {
            steps.add(MigrationStep.keycloak());
        }
        return steps;
    }


    public List<MigrationStep> choose(List<MigrationStep> steps, boolean all) {
        List<MigrationStep> chosen = new ArrayList<>();
        // given as yes with --yes, else asked
        Boolean given = null;
        if (all) {
            given = Boolean.TRUE;
        }
        for (MigrationStep step : steps) {
            MigrationHelper.show(List.of(step));
            if (prompter.confirm("--yes", given, "  Apply this step? ", true)) {
                chosen.add(step);
            }
        }
        return chosen;
    }


    public void applyFiles(Path directory, List<MigrationStep> steps) {
        for (MigrationStep step : steps) {
            if (step.getType() != MigrationStepType.ENV) {
                continue;
            }
            Path file = directory.resolve(step.getFile()).normalize();
            if (!file.startsWith(directory)) {
                throw new IllegalStateException("Migration file " + step.getFile() + " is outside the deployment.");
            }
            Map<String, String> env = fileBO.readEnv(file);
            step.getRename().forEach((from, to) -> {
                if (env.containsKey(from)) {
                    String value = env.remove(from);
                    env.putIfAbsent(to, value);
                }
            });
            step.getAdd().forEach(env::putIfAbsent);
            env.putAll(step.getSet());
            step.getRemove().forEach(env::remove);
            fileBO.writeEnv(file, env);
            ConsoleHelper.success(step.label() + ".");
        }
    }


    public void applyRunning(BaseFLNetDeployableInstance instance, List<MigrationStep> steps) {
        for (MigrationStep step : steps) {
            if (step.getType() == MigrationStepType.EXEC) {
                exec(instance, step);
                ConsoleHelper.success(step.label() + ".");
            } else if (step.getType() == MigrationStepType.KEYCLOAK) {
                keycloakMigrationBO.migrate(instance);
            }
        }
    }

    private void exec(BaseFLNetDeployableInstance instance, MigrationStep step) {
        String input = null;
        if (step.getScript() != null) {
            input = fileBO.readResource(MigrationHelper.ROOT + step.getVersion() + "/" + step.getScript());
        }
        String output = composeBO.exec(instance, step.getService(), step.getCommand(), input);
        if (!output.isBlank()) {
            ConsoleHelper.info(output.strip());
        }
    }
}

package bio.cosy.flnet.cli.migration;

import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.helper.ReleaseVersion;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One entry of migrations/&lt;version&gt;/steps.json. env changes a file of the deployment before it starts with the new
 * version, exec runs a command in a service after it started, keycloak brings the realm to the realm file.
 */
@Data
public class MigrationStep {

    // folder name, set when read
    private String version;
    @NotNull(message = "type must be env or exec")
    @JsonFormat(with = JsonFormat.Feature.ACCEPT_CASE_INSENSITIVE_VALUES)
    private MigrationStepType type;
    // client or platform; unset for both
    @JsonFormat(with = JsonFormat.Feature.ACCEPT_CASE_INSENSITIVE_VALUES)
    private DeploymentKind kind;
    @NotBlank(message = "description missing")
    private String description;

    // env: file relative to the deployment, e.g. env/orch-secrets.env
    private String file = ".env";
    private Map<String, String> rename = new LinkedHashMap<>();
    // add: only if missing, set: always
    private Map<String, String> add = new LinkedHashMap<>();
    private Map<String, String> set = new LinkedHashMap<>();
    private List<String> remove = new ArrayList<>();

    // exec: 'docker compose exec -T <service> <command>', with the script file of the folder as stdin
    private String service;
    private List<String> command = new ArrayList<>();
    private String script;

    public static MigrationStep keycloak() {
        MigrationStep step = new MigrationStep();
        step.setType(MigrationStepType.KEYCLOAK);
        step.setDescription("Bring the Keycloak realm to keycloak-realms/realm-export.json");
        return step;
    }

    public ReleaseVersion releaseVersion() {
        return ReleaseVersion.parse(version).orElseThrow();
    }

    public boolean appliesTo(DeploymentKind deploymentKind) {
        return kind == null || kind == deploymentKind;
    }

    // exec and keycloak need the running services
    public boolean needsRunning() {
        return type != MigrationStepType.ENV;
    }

    public String label() {
        if (version == null) {
            return description;
        }
        return "[" + version + "] " + description;
    }

    public List<String> details() {
        List<String> lines = new ArrayList<>();
        switch (type) {
            case ENV -> {
                rename.forEach((from, to) -> lines.add(file + ": rename " + from + " to " + to));
                add.forEach((key, value) -> lines.add(file + ": add " + key + "=" + value + " if missing"));
                set.forEach((key, value) -> lines.add(file + ": set " + key + "=" + value));
                remove.forEach(key -> lines.add(file + ": remove " + key));
            }
            case EXEC -> {
                String line = "in " + service + ": " + String.join(" ", command);
                if (script != null) {
                    line += " < " + script;
                }
                lines.add(line);
            }
            default -> {
            }
        }
        return lines;
    }

    @AssertTrue(message = "env without changes")
    boolean isEnvChanging() {
        return type != MigrationStepType.ENV || !(rename.isEmpty() && add.isEmpty() && set.isEmpty() && remove.isEmpty());
    }

    @AssertTrue(message = "exec needs service and command")
    boolean isExecComplete() {
        return type != MigrationStepType.EXEC || service != null && !command.isEmpty();
    }

    @AssertTrue(message = "keycloak is checked on every migration, it needs no step")
    boolean isNotKeycloak() {
        return type != MigrationStepType.KEYCLOAK;
    }
}

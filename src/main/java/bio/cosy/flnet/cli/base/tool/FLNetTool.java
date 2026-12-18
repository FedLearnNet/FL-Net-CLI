package bio.cosy.flnet.cli.base.tool;

import bio.cosy.flnet.cli.base.BaseFLNet;
import bio.cosy.flnet.cli.base.deployment.PlatformKeycloakConfig;
import io.quarkus.qute.TemplateData;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Delegate;

import java.util.List;
import java.util.Locale;

@TemplateData
@Getter
@Setter
public class FLNetTool extends BaseFLNet {

    private ToolType toolType = ToolType.ANALYSIS;
    private boolean federated;
    private CommunicationEngine communicationEngine = CommunicationEngine.FL_NET;
    private String description;
    private String sourceUrl;
    @NotBlank(message = "The app id is required.")
    private String appId;
    private boolean configSync;
    private boolean tracePerformance;
    private boolean projectStartup;
    private boolean prioLocalConfig;
    private boolean sendConsoleLogs;
    @NotBlank(message = "The SDK version is required.")
    private String sdkVersion;
    @NotBlank(message = "The base image is required.")
    private String baseImage;
    @Valid
    @Delegate
    private final PlatformKeycloakConfig platformKeycloak = new PlatformKeycloakConfig();

    @Override
    public String getTypeLabel() {
        return "tool";
    }


    public String getClassName() {
        return className(getName());
    }

    public String getSlug() {
        return slug(getName());
    }

    public String getNameYaml() {
        return yamlString(getName());
    }

    public String getDescriptionYaml() {
        return yamlString(getDescription());
    }

    public String getSourceUrlYaml() {
        return yamlString(getSourceUrl());
    }

    public String getType() {
        return toolType.name();
    }

    public boolean hasConfigModule() {
        return toolType.hasConfigModule();
    }

    // A Flower tool's actual config/input/output lives in flower_app/pyproject.toml and the
    // ClientApp/ServerApp code, not app.yml - so app.yml declares none of these for it.
    public List<FLNetToolField> getHyperparams() {
        return isFlower() ? List.of() : toolType.hyperparams(federated);
    }

    public List<FLNetToolField> getInputs() {
        return isFlower() ? List.of() : toolType.inputs();
    }

    public List<FLNetToolField> getOutputs() {
        return isFlower() ? List.of() : toolType.outputs(federated);
    }

    public boolean hasInputs() {
        return !getInputs().isEmpty();
    }

    public boolean isFlower() {
        return getCommunicationEngine() == CommunicationEngine.FLOWER;
    }

    public String getCommunicationEngineCliName() {
        return getCommunicationEngine().cliName();
    }

    /** The Flower App bundle's Python package name, derived from the slug (hyphens aren't valid in package names). */
    public String getPythonPackage() {
        return getSlug().replace('-', '_');
    }

    public boolean isLinkedToPlatform(String defaultAppId) {
        return appId != null && !appId.equals(defaultAppId);
    }

    @AssertTrue(message = "--federated is only supported for analysis tools.")
    boolean isFederationSupported() {
        return !federated || toolType.supportsFederated();
    }

    @AssertTrue(message = "--communication-engine flower requires --federated.")
    boolean isCommunicationEngineSupported() {
        return communicationEngine != CommunicationEngine.FLOWER || federated;
    }


    public static String className(String name) {
        StringBuilder result = new StringBuilder();
        boolean upperNext = true;
        for (char c : (name == null ? "" : name).toCharArray()) {
            if (!Character.isLetterOrDigit(c) || c > 127) {
                upperNext = true;
            } else if (upperNext) {
                result.append(Character.toUpperCase(c));
                upperNext = false;
            } else {
                result.append(c);
            }
        }
        if (result.isEmpty()) {
            return "MyApp";
        }
        return Character.isDigit(result.charAt(0)) ? "App" + result : result.toString();
    }

    public static String slug(String name) {
        String slug = (name == null ? "" : name).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return slug.isEmpty() ? "my-tool" : slug;
    }

    public static String yamlString(String value) {
        String text = value == null ? "" : value;
        return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + '"';
    }
}

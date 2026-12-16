package bio.cosy.flnet.cli.migration.keycloak;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.compose.ComposeBO;
import bio.cosy.flnet.cli.deploy.compose.ComposeConfigBO;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.JsonHelper;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.Set;

/**
 * Reads and changes the realm of the running Keycloak through kcadm.sh in its container, and reads the bundled realm file.
 */
@ApplicationScoped
public class KeycloakComposeActions {

    @Inject
    ComposeBO composeBO;

    @Inject
    ComposeConfigBO composeConfigBO;

    @Inject
    FileBO fileBO;

    @Inject
    ObjectMapper objectMapper;

    /**
     * The realm file of the deployment, with ${VAR} of the Keycloak environment filled in as Keycloak does on import;
     * other placeholders, e.g. message keys, stay.
     */
    public JsonNode loadBundledRealm(BaseFLNetDeployableInstance instance) {
        Path file = instance.resolve(KeycloakHelper.REALM_FILE);
        String text = fileBO.read(file);
        JsonNode environment = composeConfigBO.environment(instance, KeycloakHelper.SERVICE);
        String filled = JsonHelper.fillIn(text, key -> JsonHelper.findEnv(environment, key));
        return JsonHelper.read(objectMapper, filled, file.toString(), CliException.ENVIRONMENT);
    }

    public JsonNode readCurrentSettings(BaseFLNetDeployableInstance instance, String realm) {
        try {
            return read(kcadm(instance, null, "get", "realms/" + realm));
        } catch (CliException e) {
            throw new CliException("Could not read realm " + realm + " from Keycloak: " + e.getMessage()
                    + " The deployment has to run, and KC_BOOTSTRAP_ADMIN_USERNAME/PASSWORD in " + instance.getSecretsDirectory()
                    .resolve(BaseFLNetDeployableInstance.KEYCLOAK_SECRETS) + " has to be an admin of the master realm.", e.exitCode());
        }
    }

    // one field of every entry on the server, e.g. the clientId of all clients
    public Set<String> readNames(BaseFLNetDeployableInstance instance, String realm, String resource, String field) {
        return JsonHelper.fieldValues(read(kcadm(instance, null, "get", resource, "-r", realm, "--fields", field)), field);
    }

    public void updateSettings(BaseFLNetDeployableInstance instance, String realm, JsonNode settings) {
        kcadm(instance, settings.toString(), "update", "realms/" + realm, "-f", "-");
    }

    // entries that exist are skipped; the answer lists what was added
    public JsonNode partialImport(BaseFLNetDeployableInstance instance, String realm, JsonNode entries) {
        return read(kcadm(instance, entries.toString(), "create", "partialImport", "-r", realm, "-s", "ifResourceExists=SKIP", "-o", "-f", "-"));
    }

    private String kcadm(BaseFLNetDeployableInstance instance, String input, String... args) {
        return composeBO.exec(instance, KeycloakHelper.SERVICE, KeycloakHelper.kcadmCommand(args), input);
    }

    private JsonNode read(String answer) {
        return JsonHelper.read(objectMapper, answer, KeycloakHelper.ANSWER);
    }
}

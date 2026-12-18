package bio.cosy.flnet.cli.migration.keycloak;

import bio.cosy.flnet.cli.helper.JsonHelper;
import bio.cosy.flnet.cli.helper.ListHelper;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class KeycloakHelper {

    public static final String SERVICE = "keycloak";
    public static final String REALM_FILE = "keycloak-realms/realm-export.json";
    // realm entries added by a partial import
    public static final List<String> IMPORTED = List.of("clients", "roles", "groups", "users");
    // source of messages about unreadable output
    public static final String ANSWER = "the answer of Keycloak";
    // kept as they are on the server
    private static final Set<String> SKIPPED = Set.of("id", "realm", "keycloakVersion", "notBefore", "defaultRole", "smtpServer");
    // compared per key
    private static final Set<String> MAPS = Set.of("attributes", "browserSecurityHeaders");
    // the bootstrap admin of the master realm, from env/keycloak-secrets.env in the container
    private static final String KCADM = "exec /opt/keycloak/bin/kcadm.sh \"$@\" --no-config"
            + " --server \"http://localhost:8080${KC_HTTP_RELATIVE_PATH:-}\" --realm master"
            + " --user \"$KC_BOOTSTRAP_ADMIN_USERNAME\" --password \"$KC_BOOTSTRAP_ADMIN_PASSWORD\""
            // errors only, without the login line of every call
            + " 2> >(grep -v -e '^Logging into' -e '^$' >&2)";

    private KeycloakHelper() {
    }

    // the command line of kcadm.sh in the Keycloak container, logged in as the bootstrap admin
    public static List<String> kcadmCommand(String... args) {
        return ListHelper.concat(List.of("bash", "-c", KCADM, "kcadm"), List.of(args));
    }

    /**
     * The realm settings of the bundled realm that differ on the server, as an update for it; each change described in
     * changes. Lists, e.g. clients, are left to the partial import.
     */
    public static ObjectNode settingChanges(JsonNode bundled, JsonNode current, List<String> changes) {
        ObjectNode settings = JsonNodeFactory.instance.objectNode();
        for (Map.Entry<String, JsonNode> field : bundled.properties()) {
            String key = field.getKey();
            JsonNode wanted = field.getValue();
            if (SKIPPED.contains(key)) {
                continue;
            }
            if (MAPS.contains(key) && wanted.isObject()) {
                ObjectNode merged = JsonNodeFactory.instance.objectNode();
                if (current.path(key).isObject()) {
                    merged = (ObjectNode) current.get(key).deepCopy();
                }
                boolean changed = false;
                for (Map.Entry<String, JsonNode> entry : wanted.properties()) {
                    if (JsonHelper.differs(entry.getValue(), current.path(key).get(entry.getKey()))) {
                        changes.add(key + "." + entry.getKey() + ": " + JsonHelper.text(current.path(key).get(entry.getKey())) + " -> "
                                + JsonHelper.text(entry.getValue()));
                        merged.set(entry.getKey(), entry.getValue());
                        changed = true;
                    }
                }
                if (changed) {
                    settings.set(key, merged);
                }
            } else if (!wanted.isObject() && !wanted.isArray() && JsonHelper.differs(wanted, current.get(key))) {
                changes.add(key + ": " + JsonHelper.text(current.get(key)) + " -> " + JsonHelper.text(wanted));
                settings.set(key, wanted);
            }
        }
        return settings;
    }

    // what a partial import added, e.g. "client local-learning-api"
    public static List<String> added(JsonNode importResult) {
        List<String> added = new ArrayList<>();
        importResult.path("results").forEach(entry -> {
            if ("ADDED".equals(entry.path("action").asString())) {
                added.add(entry.path("resourceType").asString().toLowerCase() + " " + entry.path("resourceName").asString());
            }
        });
        return added;
    }
}

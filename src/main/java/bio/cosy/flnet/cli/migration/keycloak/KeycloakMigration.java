package bio.cosy.flnet.cli.migration.keycloak;

import lombok.Data;
import lombok.NoArgsConstructor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/**
 * What the running realm lacks of the bundled one.
 */
@Data
@NoArgsConstructor
public class KeycloakMigration {
    private String realm;
    // the realm settings to update, only changed ones
    private ObjectNode settings;
    // readable, e.g. "passwordPolicy: (unset) -> length(12)"
    private List<String> changes = new ArrayList<>();
    // e.g. "client datamodeler-api"
    private List<String> missing = new ArrayList<>();
    // clients, roles, groups and users of the bundled realm
    private JsonNode partialImport;

    public boolean isUpToDate() {
        return changes.isEmpty() && missing.isEmpty();
    }
}

package bio.cosy.flnet.cli.migration.keycloak;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class KeycloakHelperTest {

    private final ObjectMapper objectMapper = new JsonMapper();

    @Test
    void updatesOnlyChangedSettings() {
        JsonNode bundled = objectMapper.readTree("""
                {"id": "a", "realm": "FLNet-Client", "keycloakVersion": "26.4.7", "passwordPolicy": "length(12) and notUsername",
                 "bruteForceProtected": true, "accessTokenLifespan": 7200, "displayNameHtml": "",
                 "attributes": {"cibaInterval": "5", "frontendUrl": ""}, "clients": [{"clientId": "local-learning-api"}]}""");
        JsonNode current = objectMapper.readTree("""
                {"id": "b", "realm": "FLNet-Client", "keycloakVersion": "26.8.0", "bruteForceProtected": false,
                 "accessTokenLifespan": 7200, "attributes": {"cibaInterval": "10", "custom": "x"}}""");
        List<String> changes = new ArrayList<>();

        ObjectNode settings = KeycloakHelper.settingChanges(bundled, current, changes);

        assertEquals(List.of("passwordPolicy: (unset) -> 'length(12) and notUsername'", "bruteForceProtected: false -> true",
                "attributes.cibaInterval: '10' -> '5'"), changes);
        assertEquals(objectMapper.readTree("""
                {"passwordPolicy": "length(12) and notUsername", "bruteForceProtected": true,
                 "attributes": {"cibaInterval": "5", "custom": "x"}}"""), settings);
    }

    @Test
    void anUpToDateRealmNeedsNothing() {
        JsonNode realm = objectMapper.readTree("""
                {"realm": "R", "bruteForceProtected": true, "attributes": {"a": "1"}}""");
        List<String> changes = new ArrayList<>();

        assertFalse(KeycloakHelper.settingChanges(realm, realm, changes).properties().iterator().hasNext());
        assertEquals(List.of(), changes);
    }

    @Test
    void addedListsOnlyNewResources() {
        JsonNode result = objectMapper.readTree("""
                {"results": [{"action": "ADDED", "resourceType": "CLIENT", "resourceName": "local-learning-api"},
                 {"action": "SKIPPED", "resourceType": "USER", "resourceName": "admin"}]}""");

        assertEquals(List.of("client local-learning-api"), KeycloakHelper.added(result));
    }
}

package bio.cosy.flnet.cli.helper;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonHelperTest {

    private final ObjectMapper objectMapper = new JsonMapper();

    @Test
    void readFailsWithTheSourceAndExitCode() {
        CliException e = assertThrows(CliException.class, () -> JsonHelper.read(objectMapper, "{", "the realm", CliException.ENVIRONMENT));

        assertTrue(e.getMessage().startsWith("Could not read the realm: "));
        assertEquals(CliException.ENVIRONMENT, e.exitCode());
        assertEquals(CliException.FAILURE, assertThrows(CliException.class, () -> JsonHelper.read(objectMapper, "{", "x")).exitCode());
    }

    @Test
    void missingEqualsEmptyAndNumbersEqualTheirText() {
        JsonNode node = objectMapper.readTree("""
                {"empty": "", "five": "5", "number": 5, "on": true}""");

        assertFalse(JsonHelper.differs(node.get("empty"), null));
        assertFalse(JsonHelper.differs(node.get("number"), node.get("five")));
        assertTrue(JsonHelper.differs(node.get("on"), null));
        assertTrue(JsonHelper.differs(node.get("number"), node.get("on")));
    }

    @Test
    void textQuotesStringsOnly() {
        JsonNode node = objectMapper.readTree("""
                {"name": "a", "number": 5, "none": null}""");

        assertEquals("'a'", JsonHelper.text(node.get("name")));
        assertEquals("5", JsonHelper.text(node.get("number")));
        assertEquals("(unset)", JsonHelper.text(node.get("none")));
        assertEquals("(unset)", JsonHelper.text(node.get("absent")));
    }

    @Test
    void fieldValuesAndPick() {
        JsonNode node = objectMapper.readTree("""
                {"clients": [{"clientId": "a"}, {"clientId": "b"}], "roles": [], "other": 1}""");

        assertEquals(Set.of("a", "b"), JsonHelper.fieldValues(node.get("clients"), "clientId"));
        assertEquals(objectMapper.readTree("""
                {"clients": [{"clientId": "a"}, {"clientId": "b"}], "roles": []}"""), JsonHelper.pick(node, List.of("clients", "roles", "users")));
    }

    @Test
    void fillInEscapesValuesAndKeepsTheRest() {
        Map<String, String> values = Map.of("SECRET", "se\"cret", "URL", "https://site.example");

        String result = JsonHelper.fillIn("""
                {"secret": "${SECRET}", "url": "${URL}/app", "other": "${UNKNOWN}", "description": "${role_view-users}"}""",
                values::get);

        JsonNode parsed = objectMapper.readTree(result);
        assertEquals("se\"cret", parsed.path("secret").asString());
        assertEquals("https://site.example/app", parsed.path("url").asString());
        assertEquals("${UNKNOWN}", parsed.path("other").asString());
        assertEquals("${role_view-users}", parsed.path("description").asString());
    }

    @Test
    void findEnvReadsMapsAndLists() {
        JsonNode map = objectMapper.readTree("""
                {"POSTGRES_DB": "orch", "EMPTY": ""}""");
        JsonNode list = objectMapper.readTree("""
                ["POSTGRES_DB=orch", "EMPTY=", "URL=https://a.example/?x=1"]""");

        assertEquals("orch", JsonHelper.findEnv(map, "POSTGRES_DB"));
        assertEquals("orch", JsonHelper.findEnv(list, "POSTGRES_DB"));
        assertEquals("https://a.example/?x=1", JsonHelper.findEnv(list, "URL"));
        assertNull(JsonHelper.findEnv(map, "EMPTY"));
        assertNull(JsonHelper.findEnv(list, "EMPTY"));
        assertNull(JsonHelper.findEnv(list, "POSTGRES"));
    }

    @Test
    void escapeLeavesOutTheQuotes() {
        assertEquals("se\\\"cret\\\\", JsonHelper.escape("se\"cret\\"));
    }
}

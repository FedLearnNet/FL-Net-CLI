package bio.cosy.flnet.cli.helper;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class JsonHelper {

    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]*)}");

    private JsonHelper() {
    }

    // source names what is read, e.g. "the answer of Keycloak"
    public static JsonNode read(ObjectMapper objectMapper, String json, String source) {
        return read(objectMapper, json, source, CliException.FAILURE);
    }

    public static JsonNode read(ObjectMapper objectMapper, String json, String source, int exitCode) {
        try {
            return objectMapper.readTree(json);
        } catch (JacksonException e) {
            throw new CliException("Could not read " + source + ": " + e.getMessage(), exitCode);
        }
    }

    // absent or JSON null
    public static boolean isMissing(JsonNode value) {
        return value == null || value.isNull();
    }

    // a missing value equals an empty one, as servers leave empty values out; "5" equals 5
    public static boolean differs(JsonNode wanted, JsonNode current) {
        if (isMissing(current)) {
            return !(wanted.isNull() || wanted.isString() && wanted.asString().isEmpty());
        }
        return !wanted.equals(current) && !wanted.asString().equals(current.asString());
    }

    // for messages: strings quoted, missing values as (unset)
    public static String text(JsonNode value) {
        if (isMissing(value)) {
            return "(unset)";
        }
        if (value.isString()) {
            return "'" + value.asString() + "'";
        }
        return value.toString();
    }

    // one field of every entry of an array, e.g. the names of all clients
    public static Set<String> fieldValues(JsonNode array, String field) {
        Set<String> values = new HashSet<>();
        array.forEach(entry -> values.add(entry.path(field).asString()));
        return values;
    }

    /**
     * The value of a variable in an environment as compose and Kubernetes write it: a map, or a list of KEY=value. Null if
     * unset or empty.
     */
    public static String findEnv(JsonNode environment, String key) {
        if (environment.isObject()) {
            String value = environment.path(key).asString("");
            if (value.isEmpty()) {
                return null;
            }
            return value;
        }
        for (JsonNode entry : environment) {
            String text = entry.asString();
            if (text.startsWith(key + "=") && text.length() > key.length() + 1) {
                return text.substring(key.length() + 1);
            }
        }
        return null;
    }

    // a copy with only these keys, those the source lacks left out
    public static ObjectNode pick(JsonNode source, Collection<String> keys) {
        ObjectNode picked = JsonNodeFactory.instance.objectNode();
        keys.stream().filter(source::has).forEach(key -> picked.set(key, source.get(key)));
        return picked;
    }

    /**
     * The JSON text with each ${VAR} replaced by its JSON-escaped value; a variable without value, or a placeholder that is
     * no variable, e.g. a message key, stays.
     */
    public static String fillIn(String json, UnaryOperator<String> values) {
        Matcher matcher = VARIABLE.matcher(json);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String value = values.apply(matcher.group(1));
            String replacement = matcher.group();
            if (value != null) {
                replacement = escape(value);
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    // JSON-escaped without the quotes, to put into a JSON string
    public static String escape(String value) {
        String quoted = JsonNodeFactory.instance.stringNode(value).toString();
        return quoted.substring(1, quoted.length() - 1);
    }
}

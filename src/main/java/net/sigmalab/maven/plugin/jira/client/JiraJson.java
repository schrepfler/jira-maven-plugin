package net.sigmalab.maven.plugin.jira.client;

import java.net.URI;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads Jira's JSON into the plugin's records. Lenient by design: a missing or unexpected value becomes null or
 * empty, so responses of older Jira versions, Data Center and Cloud all read.
 */
final class JiraJson {

    static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** Jira's timestamp format, such as 2026-12-01T10:00:00.000+0000; ISO offsets (+00:00) also read. */
    private static final DateTimeFormatter TIMESTAMP = new DateTimeFormatterBuilder()
            .append(DateTimeFormatter.ISO_LOCAL_DATE_TIME).optionalStart().appendOffset("+HHMM", "Z").optionalEnd()
            .optionalStart().appendOffset("+HH:MM", "Z").optionalEnd().toFormatter();

    private JiraJson() {
    }

    static JsonNode parse(String body) {
        if ( body == null || body.isBlank() ) {
            return MAPPER.missingNode();
        }
        return MAPPER.readTree(body);
    }

    /** A text value, or null when the node is missing, null, or not a plain value. */
    static String text(JsonNode node) {
        if ( node == null || node.isMissingNode() || node.isNull() || node.isArray() || node.isObject() ) {
            return null;
        }
        return node.isString() ? node.stringValue() : node.asString();
    }

    static JiraVersion version(JsonNode node) {
        String id = text(node.path("id"));
        Long versionId = null;
        if ( id != null ) {
            try {
                versionId = Long.valueOf(id.trim());
            } catch (NumberFormatException e) {
                versionId = null;
            }
        }
        String self = text(node.path("self"));
        return new JiraVersion(versionId, text(node.path("name")), text(node.path("description")),
                node.path("released").asBoolean(false), node.path("archived").asBoolean(false),
                date(text(node.path("releaseDate"))), self != null ? uri(self) : null);
    }

    static List<JiraVersion> versions(JsonNode array) {
        List<JiraVersion> versions = new ArrayList<>();
        if ( array.isArray() ) {
            for ( JsonNode node : array.values() ) {
                versions.add(version(node));
            }
        }
        return versions;
    }

    /**
     * @param names field id to display name, from the response's {@code names} (expand=names); may be empty
     */
    static JiraIssue issue(JsonNode node, Map<String, String> names) {
        JsonNode f = node.path("fields");
        Map<String, String> allNames = new LinkedHashMap<>(names);
        allNames.putAll(names(node.path("names")));

        Map<String, JiraField> fields = new LinkedHashMap<>();
        if ( f.isObject() ) {
            for ( Map.Entry<String, JsonNode> field : f.properties() ) {
                String id = field.getKey();
                fields.put(id, new JiraField(id, allNames.getOrDefault(id, id), field.getValue()));
            }
        }
        return new JiraIssue(text(node.path("key")), text(f.path("summary")), name(f.path("issuetype")),
                name(f.path("status")), name(f.path("priority")), name(f.path("resolution")), user(f.path("assignee")),
                user(f.path("reporter")), nameList(f.path("components")), textList(f.path("labels")),
                versions(f.path("fixVersions")), timestamp(text(f.path("created"))),
                timestamp(text(f.path("updated"))), date(text(f.path("duedate"))), fields);
    }

    static Map<String, String> names(JsonNode node) {
        if ( !node.isObject() ) {
            return Collections.emptyMap();
        }
        Map<String, String> names = new LinkedHashMap<>();
        for ( Map.Entry<String, JsonNode> name : node.properties() ) {
            String value = text(name.getValue());
            if ( value != null ) {
                names.put(name.getKey(), value);
            }
        }
        return names;
    }

    static List<JiraIssue> issues(JsonNode page) {
        Map<String, String> names = names(page.path("names"));
        List<JiraIssue> issues = new ArrayList<>();
        if ( page.path("issues").isArray() ) {
            for ( JsonNode issue : page.path("issues").values() ) {
                issues.add(issue(issue, names));
            }
        }
        return issues;
    }

    static SearchPage serverPage(JsonNode page) {
        JsonNode total = page.path("total");
        return new SearchPage(issues(page), total.isNumber() ? total.asInt() : null, null);
    }

    static SearchPage cloudPage(JsonNode page) {
        String token = text(page.path("nextPageToken"));
        boolean last = page.path("isLast").asBoolean(false);
        return new SearchPage(issues(page), null, last || token == null || token.isEmpty() ? null : token);
    }

    /** Jira's errorMessages and errors joined, or the start of the body when it is not Jira's error JSON. */
    static String errorMessage(String body) {
        List<String> messages = new ArrayList<>();
        try {
            JsonNode error = parse(body);
            for ( JsonNode message : error.path("errorMessages").values() ) {
                String text = text(message);
                if ( text != null && !text.isBlank() ) {
                    messages.add(text);
                }
            }
            for ( Map.Entry<String, String> field : names(error.path("errors")).entrySet() ) {
                messages.add(field.getKey() + ": " + field.getValue());
            }
            String message = text(error.path("message"));
            if ( messages.isEmpty() && message != null ) {
                messages.add(message);
            }
        } catch (JacksonException e) {
            // Not JSON: fall back to the body itself.
        }
        if ( !messages.isEmpty() ) {
            return String.join("; ", messages);
        }
        String text = body == null ? "" : body.strip().replaceAll("\\s+", " ");
        return text.length() > 300 ? text.substring(0, 300) + "..." : text;
    }

    private static String name(JsonNode node) {
        String name = text(node.path("name"));
        return name != null ? name : text(node.path("value"));
    }

    private static JiraUser user(JsonNode node) {
        if ( !node.isObject() ) {
            return null;
        }
        return new JiraUser(text(node.path("name")), text(node.path("displayName")));
    }

    private static List<String> nameList(JsonNode array) {
        List<String> names = new ArrayList<>();
        for ( JsonNode node : array.values() ) {
            String name = name(node);
            if ( name != null ) {
                names.add(name);
            }
        }
        return names;
    }

    private static List<String> textList(JsonNode array) {
        List<String> texts = new ArrayList<>();
        for ( JsonNode node : array.values() ) {
            String text = text(node);
            if ( text != null ) {
                texts.add(text);
            }
        }
        return texts;
    }

    static OffsetDateTime timestamp(String text) {
        if ( text == null || text.isBlank() ) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text.trim(), TIMESTAMP);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static LocalDate date(String text) {
        if ( text == null || text.isBlank() ) {
            return null;
        }
        try {
            return LocalDate.parse(text.trim().length() > 10 ? text.trim().substring(0, 10) : text.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static URI uri(String text) {
        try {
            return URI.create(text.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}

package net.sigmalab.maven.plugin.jira.formats;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import net.sigmalab.maven.plugin.jira.client.JiraField;
import net.sigmalab.maven.plugin.jira.client.JiraIssue;
import net.sigmalab.maven.plugin.jira.client.JiraUser;
import net.sigmalab.maven.plugin.jira.client.JiraVersion;
import tools.jackson.databind.JsonNode;

/**
 * The issue fields that release notes can show as columns, or group issues by.
 * <p>
 * Built-in columns: {@value #BUILT_IN_NAMES}. Any custom field can be shown by its id, such as
 * {@code customfield_10010}. Column names are case-insensitive.
 */
public final class IssueColumns {

    /** The columns release notes show when none are configured. */
    public static final List<String> DEFAULT = Collections.unmodifiableList(Arrays.asList("key", "summary"));

    static final String BUILT_IN_NAMES = "key, summary, type, status, priority, resolution, assignee, reporter, "
            + "components, labels, fixVersions, created, updated, due";

    private static final Pattern CUSTOM_FIELD = Pattern.compile("customfield_\\d+");

    private static final Map<String, Column> BUILT_IN = new LinkedHashMap<>();

    static {
        add("key", "Key", JiraIssue::key);
        add("summary", "Summary", JiraIssue::summary);
        add("type", "Type", JiraIssue::type);
        add("status", "Status", JiraIssue::status);
        add("priority", "Priority", JiraIssue::priority);
        add("resolution", "Resolution", JiraIssue::resolution);
        add("assignee", "Assignee", i -> user(i.assignee()));
        add("reporter", "Reporter", i -> user(i.reporter()));
        add("components", "Components", i -> String.join(", ", i.components()));
        add("labels", "Labels", i -> String.join(", ", i.labels()));
        add("fixVersions", "Fix versions", i -> i.fixVersions().stream().map(JiraVersion::name)
                .collect(Collectors.joining(", ")));
        add("created", "Created", i -> date(i.created()));
        add("updated", "Updated", i -> date(i.updated()));
        add("due", "Due", i -> date(i.due()));
    }

    private IssueColumns() {
    }

    private static void add(String id, String title, Function<JiraIssue, String> value) {
        BUILT_IN.put(id.toLowerCase(Locale.ROOT), new Column(id, title, value));
    }

    /** One column: its configured id, its heading, and how its text is read from an issue. */
    public static final class Column {
        private final String id;
        private final String title;
        private final Function<JiraIssue, String> value;

        private Column(String id, String title, Function<JiraIssue, String> value) {
            this.id = id;
            this.title = title;
            this.value = value;
        }

        public String id() {
            return id;
        }

        /** The heading: a built-in column's title, or a custom field's name as Jira reports it. */
        public String title(Iterable<JiraIssue> issues) {
            if ( !isKey() && CUSTOM_FIELD.matcher(id).matches() && issues != null ) {
                for ( JiraIssue issue : issues ) {
                    JiraField field = issue.field(id);
                    if ( field != null && field.name() != null && !field.name().equals(id) ) {
                        return field.name();
                    }
                }
            }
            return title;
        }

        /** The column's plain text for an issue; never null. */
        public String text(JiraIssue issue) {
            String text = value.apply(issue);
            return text != null ? text : "";
        }

        public boolean isKey() {
            return "key".equals(id);
        }
    }

    /**
     * @param names configured column names; null or empty means {@link #DEFAULT}
     * @throws IllegalArgumentException naming the unknown columns
     */
    public static List<Column> parse(List<String> names) {
        List<String> wanted = names == null || names.isEmpty() ? DEFAULT : names;
        List<Column> columns = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for ( String name : wanted ) {
            if ( name == null || name.trim().isEmpty() ) {
                continue;
            }
            Column column = column(name.trim());
            if ( column == null ) {
                unknown.add(name.trim());
            } else {
                columns.add(column);
            }
        }
        if ( !unknown.isEmpty() ) {
            throw new IllegalArgumentException("Unknown release-notes column(s) " + unknown + ". Use " + BUILT_IN_NAMES
                    + ", or a custom field id such as customfield_10010.");
        }
        return columns;
    }

    /** @return the column with this name, or null if there is none */
    public static Column column(String name) {
        Column builtIn = BUILT_IN.get(name.toLowerCase(Locale.ROOT));
        if ( builtIn != null ) {
            return builtIn;
        }
        if ( CUSTOM_FIELD.matcher(name).matches() ) {
            return new Column(name, name, i -> fieldText(i.field(name)));
        }
        return null;
    }

    private static String user(JiraUser user) {
        return user != null ? user.display() : "";
    }

    private static String date(OffsetDateTime date) {
        return date != null ? date.toLocalDate().toString() : "";
    }

    private static String date(LocalDate date) {
        return date != null ? date.toString() : "";
    }

    private static String fieldText(JiraField field) {
        return field != null ? jsonText(field.value()) : "";
    }

    /** Renders a custom field's JSON value: options and users by their name, arrays comma-separated. */
    static String jsonText(JsonNode value) {
        if ( value == null || value.isMissingNode() || value.isNull() ) {
            return "";
        }
        if ( value.isArray() ) {
            List<String> parts = new ArrayList<>();
            for ( JsonNode element : value.values() ) {
                String part = jsonText(element);
                if ( !part.isEmpty() ) {
                    parts.add(part);
                }
            }
            return String.join(", ", parts);
        }
        if ( value.isObject() ) {
            for ( String key : new String[] { "value", "displayName", "name", "key" } ) {
                if ( value.has(key) ) {
                    return jsonText(value.get(key));
                }
            }
            return value.toString();
        }
        return value.isString() ? value.stringValue() : value.asString();
    }
}

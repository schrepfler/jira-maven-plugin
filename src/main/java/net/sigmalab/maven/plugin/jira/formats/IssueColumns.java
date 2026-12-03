package net.sigmalab.maven.plugin.jira.formats;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import org.codehaus.jettison.json.JSONArray;
import org.codehaus.jettison.json.JSONObject;

import com.atlassian.jira.rest.client.api.NamedEntity;
import com.atlassian.jira.rest.client.api.domain.BasicUser;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.IssueField;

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
        add("key", "Key", Issue::getKey);
        add("summary", "Summary", Issue::getSummary);
        add("type", "Type", i -> name(i.getIssueType()));
        add("status", "Status", i -> name(i.getStatus()));
        add("priority", "Priority", i -> name(i.getPriority()));
        add("resolution", "Resolution", i -> name(i.getResolution()));
        add("assignee", "Assignee", i -> user(i.getAssignee()));
        add("reporter", "Reporter", i -> user(i.getReporter()));
        add("components", "Components", i -> names(i.getComponents()));
        add("labels", "Labels", i -> i.getLabels() == null ? "" : String.join(", ", i.getLabels()));
        add("fixVersions", "Fix versions", i -> names(i.getFixVersions()));
        add("created", "Created", i -> date(i.getCreationDate()));
        add("updated", "Updated", i -> date(i.getUpdateDate()));
        add("due", "Due", i -> date(i.getDueDate()));
    }

    private IssueColumns() {
    }

    private static void add(String id, String title, Function<Issue, String> value) {
        BUILT_IN.put(id.toLowerCase(Locale.ROOT), new Column(id, title, value));
    }

    /** One column: its configured id, its heading, and how its text is read from an issue. */
    public static final class Column {
        private final String id;
        private final String title;
        private final Function<Issue, String> value;

        private Column(String id, String title, Function<Issue, String> value) {
            this.id = id;
            this.title = title;
            this.value = value;
        }

        public String id() {
            return id;
        }

        /** The heading: a built-in column's title, or a custom field's name as Jira reports it. */
        public String title(Iterable<Issue> issues) {
            if ( !isKey() && CUSTOM_FIELD.matcher(id).matches() && issues != null ) {
                for ( Issue issue : issues ) {
                    IssueField field = issue.getField(id);
                    if ( field != null && field.getName() != null ) {
                        return field.getName();
                    }
                }
            }
            return title;
        }

        /** The column's plain text for an issue; never null. */
        public String text(Issue issue) {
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
            return new Column(name, name, i -> fieldText(i.getField(name)));
        }
        return null;
    }

    private static String name(NamedEntity entity) {
        return entity != null ? entity.getName() : "";
    }

    private static String user(BasicUser user) {
        if ( user == null ) {
            return "";
        }
        return user.getDisplayName() != null ? user.getDisplayName() : user.getName();
    }

    private static String names(Iterable<? extends NamedEntity> entities) {
        if ( entities == null ) {
            return "";
        }
        return StreamSupport.stream(entities.spliterator(), false).filter(Objects::nonNull).map(NamedEntity::getName)
                .collect(Collectors.joining(", "));
    }

    private static String date(OffsetDateTime date) {
        return date != null ? date.toLocalDate().toString() : "";
    }

    private static String fieldText(IssueField field) {
        return field != null ? jsonText(field.getValue()) : "";
    }

    /** Renders a custom field's JSON value: options and users by their name, arrays comma-separated. */
    static String jsonText(Object value) {
        if ( value == null || JSONObject.NULL.equals(value) ) {
            return "";
        }
        if ( value instanceof JSONArray ) {
            JSONArray array = (JSONArray) value;
            List<String> parts = new ArrayList<>();
            for ( int i = 0; i < array.length(); i++ ) {
                String part = jsonText(array.opt(i));
                if ( !part.isEmpty() ) {
                    parts.add(part);
                }
            }
            return String.join(", ", parts);
        }
        if ( value instanceof JSONObject ) {
            JSONObject object = (JSONObject) value;
            for ( String key : new String[] { "value", "displayName", "name", "key" } ) {
                if ( object.has(key) ) {
                    return jsonText(object.opt(key));
                }
            }
            return object.toString();
        }
        return String.valueOf(value);
    }
}

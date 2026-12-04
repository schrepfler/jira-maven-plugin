package net.sigmalab.maven.plugin.jira.client;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An issue with the fields release notes and the goals read. Values Jira did not send are null (single values) or
 * empty (lists and maps), never an error.
 *
 * @param type issue type name; {@code status}, {@code priority} and {@code resolution} are names too
 * @param fields every field by id, with its display name, including custom fields
 */
public record JiraIssue(String key, String summary, String type, String status, String priority, String resolution,
        JiraUser assignee, JiraUser reporter, List<String> components, List<String> labels,
        List<JiraVersion> fixVersions, OffsetDateTime created, OffsetDateTime updated, LocalDate due,
        Map<String, JiraField> fields) {

    public JiraIssue {
        components = components != null ? List.copyOf(components) : List.of();
        labels = labels != null ? List.copyOf(labels) : List.of();
        fixVersions = fixVersions != null ? List.copyOf(fixVersions) : List.of();
        // Not Map.copyOf: that would lose the order Jira sent the fields in.
        fields = fields != null ? Collections.unmodifiableMap(new LinkedHashMap<>(fields)) : Map.of();
    }

    /** An issue with only a key and summary, such as for tests and custom formats. */
    public static JiraIssue of(String key, String summary) {
        return new JiraIssue(key, summary, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /** A field by id, such as {@code customfield_10010}; null when the issue does not have it. */
    public JiraField field(String id) {
        return fields.get(id);
    }
}

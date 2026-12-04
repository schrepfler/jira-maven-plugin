package net.sigmalab.maven.plugin.jira.client;

import tools.jackson.databind.JsonNode;

/**
 * An issue field the plugin has no dedicated accessor for, such as a custom field.
 *
 * @param name the field's display name in Jira; the id when Jira did not report names
 * @param value the field's JSON value as Jira sent it
 */
public record JiraField(String id, String name, JsonNode value) {
}

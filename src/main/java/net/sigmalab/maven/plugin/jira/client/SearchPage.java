package net.sigmalab.maven.plugin.jira.client;

import java.util.List;

/**
 * One page of a JQL search.
 *
 * @param total how many issues match in all; null on Jira Cloud, which does not report it
 * @param nextPageToken the token for the next page on Jira Cloud; null on the last page and on Server
 */
public record SearchPage(List<JiraIssue> issues, Integer total, String nextPageToken) {

    public SearchPage {
        issues = issues != null ? List.copyOf(issues) : List.of();
    }
}

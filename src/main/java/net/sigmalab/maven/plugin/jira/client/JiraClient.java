package net.sigmalab.maven.plugin.jira.client;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The Jira REST calls the plugin makes. Every call throws {@link JiraException} when Jira answers with an error or
 * cannot be reached.
 */
public interface JiraClient extends AutoCloseable {

    /** The project's versions, in the project's order. */
    List<JiraVersion> versions(String projectKey);

    /** Creates an unreleased version; description and startDate may be null (not set). */
    JiraVersion createVersion(String projectKey, String name, String description, LocalDate startDate);

    /** Replaces the version's description, leaving its other fields as they are. */
    JiraVersion updateVersionDescription(JiraVersion version, String description);

    /** Marks the version released on the given date. */
    JiraVersion releaseVersion(String projectKey, JiraVersion version, LocalDate releaseDate);

    /** Replaces the issue's fix versions with these version ids. */
    void setFixVersions(String issueKey, List<Long> versionIds);

    /** Jira Server / Data Center search ({@code /search}), paged with startAt. */
    SearchPage searchServer(String jql, int startAt, int maxResults);

    /** Jira Cloud search ({@code /search/jql}), paged with nextPageToken (null for the first page). */
    SearchPage searchCloud(String jql, String nextPageToken, int maxResults);

    /**
     * Whether Jira Cloud lets the version be released now (approvals, custom release stages). Empty when the Jira
     * has no such thing, such as Jira Server and Data Center.
     *
     * @throws JiraException when Jira Cloud could not be asked
     */
    default Optional<ReleaseReadiness> releaseReadiness(JiraVersion version) {
        return Optional.empty();
    }

    @Override
    default void close() {
    }
}

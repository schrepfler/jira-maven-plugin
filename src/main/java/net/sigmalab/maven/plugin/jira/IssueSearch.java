package net.sigmalab.maven.plugin.jira;

import java.util.ArrayList;
import java.util.List;

import net.sigmalab.maven.plugin.jira.client.JiraClient;
import net.sigmalab.maven.plugin.jira.client.JiraException;
import net.sigmalab.maven.plugin.jira.client.JiraIssue;
import net.sigmalab.maven.plugin.jira.client.SearchPage;

/** A JQL search, page by page: Jira Server's /search (startAt) or Jira Cloud's /search/jql (nextPageToken). */
final class IssueSearch {

    /** Issues requested per search call; Jira may return fewer per page than asked for. */
    static final int PAGE_SIZE = 100;

    /**
     * The issues found, up to the maximum.
     *
     * @param matched when truncated, how many issues matched (such as "250", or "more than 100" on Cloud)
     */
    record Found(List<JiraIssue> issues, boolean truncated, String matched) {
    }

    private IssueSearch() {
    }

    static Found search(JiraClient client, boolean cloud, String jql, int maxIssues) {
        return cloud ? searchCloud(client, jql, maxIssues) : searchServer(client, jql, maxIssues);
    }

    /** Jira Server / Data Center: /search, paged with startAt. */
    private static Found searchServer(JiraClient client, String jql, int maxIssues) {
        List<JiraIssue> issues = new ArrayList<>();
        int total = 0;
        while ( issues.size() < maxIssues ) {
            int pageSize = Math.min(PAGE_SIZE, maxIssues - issues.size());
            SearchPage page = client.searchServer(jql, issues.size(), pageSize);
            total = (page.total() != null ? page.total() : 0);

            int received = addUpToMax(issues, page, maxIssues);
            if ( received == 0 || issues.size() >= total ) {
                break;
            }
        }
        return new Found(issues, total > issues.size(), String.valueOf(total));
    }

    /** Jira Cloud: /search/jql, paged with nextPageToken; the total is not reported. */
    private static Found searchCloud(JiraClient client, String jql, int maxIssues) {
        List<JiraIssue> issues = new ArrayList<>();
        String nextPageToken = null;
        do {
            int pageSize = Math.min(PAGE_SIZE, maxIssues - issues.size());
            SearchPage page = client.searchCloud(jql, nextPageToken, pageSize);
            int received = addUpToMax(issues, page, maxIssues);
            nextPageToken = page.nextPageToken();
            if ( received == 0 ) {
                break;
            }
        } while ( nextPageToken != null && issues.size() < maxIssues );

        return new Found(issues, nextPageToken != null, "more than " + issues.size());
    }

    private static int addUpToMax(List<JiraIssue> issues, SearchPage page, int maxIssues) {
        int received = 0;
        for ( JiraIssue issue : page.issues() ) {
            if ( issues.size() >= maxIssues ) {
                break;
            }
            issues.add(issue);
            received++;
        }
        return received;
    }

    /** Jira Cloud answers the removed classic search with 410 Gone, or an error pointing at /search/jql. */
    static boolean isRemovedSearchApi(JiraException e) {
        boolean gone = e.status().isPresent() && e.status().getAsInt() == 410;
        String message = String.valueOf(e.getMessage());
        return gone || message.contains("search/jql") || message.contains("has been removed");
    }
}

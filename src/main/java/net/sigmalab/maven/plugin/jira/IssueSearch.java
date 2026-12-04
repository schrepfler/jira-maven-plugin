package net.sigmalab.maven.plugin.jira;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.RestClientException;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.SearchResult;

/** A JQL search, page by page: Jira Server's /search (startAt) or Jira Cloud's /search/jql (nextPageToken). */
final class IssueSearch {

    /** Issues requested per search call; Jira may return fewer per page than asked for. */
    static final int PAGE_SIZE = 100;

    /**
     * Fields requested from Jira Cloud's /search/jql, which returns only issue ids unless fields are named.
     * The classic search returns the navigable fields by default.
     */
    static final Set<String> CLOUD_SEARCH_FIELDS = Collections.singleton("*navigable");

    /**
     * The issues found, up to the maximum.
     *
     * @param matched when truncated, how many issues matched (such as "250", or "more than 100" on Cloud)
     */
    record Found(List<Issue> issues, boolean truncated, String matched) {
    }

    private IssueSearch() {
    }

    static Found search(JiraRestClient restClient, boolean cloud, String jql, int maxIssues) {
        return cloud ? searchCloud(restClient, jql, maxIssues) : searchServer(restClient, jql, maxIssues);
    }

    /** Jira Server / Data Center: /search, paged with startAt. */
    private static Found searchServer(JiraRestClient restClient, String jql, int maxIssues) {
        List<Issue> issues = new ArrayList<>();
        int total = 0;
        while ( issues.size() < maxIssues ) {
            int pageSize = Math.min(PAGE_SIZE, maxIssues - issues.size());
            SearchResult page = restClient.getSearchClient().searchJql(jql, pageSize, issues.size(), null).claim();
            total = page.getTotal();

            int received = addUpToMax(issues, page, maxIssues);
            if ( received == 0 || issues.size() >= total ) {
                break;
            }
        }
        return new Found(issues, total > issues.size(), String.valueOf(total));
    }

    /** Jira Cloud: /search/jql, paged with nextPageToken; the total is not reported. */
    private static Found searchCloud(JiraRestClient restClient, String jql, int maxIssues) {
        List<Issue> issues = new ArrayList<>();
        String nextPageToken = null;
        do {
            int pageSize = Math.min(PAGE_SIZE, maxIssues - issues.size());
            SearchResult page = restClient.getSearchClient()
                    .enhancedSearchJql(jql, pageSize, nextPageToken, CLOUD_SEARCH_FIELDS, null).claim();
            int received = addUpToMax(issues, page, maxIssues);
            nextPageToken = page.getNextPageToken();
            if ( received == 0 ) {
                break;
            }
        } while ( nextPageToken != null && issues.size() < maxIssues );

        return new Found(issues, nextPageToken != null, "more than " + issues.size());
    }

    private static int addUpToMax(List<Issue> issues, SearchResult page, int maxIssues) {
        int received = 0;
        for ( Issue issue : page.getIssues() ) {
            if ( issues.size() >= maxIssues ) {
                break;
            }
            issues.add(issue);
            received++;
        }
        return received;
    }

    /** Jira Cloud answers the removed classic search with 410 Gone, or an error pointing at /search/jql. */
    static boolean isRemovedSearchApi(RestClientException e) {
        boolean gone = e.getStatusCode().isPresent() && e.getStatusCode().get() == 410;
        String message = String.valueOf(e.getMessage());
        return gone || message.contains("search/jql") || message.contains("has been removed");
    }
}

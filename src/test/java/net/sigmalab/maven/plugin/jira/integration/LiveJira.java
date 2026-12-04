package net.sigmalab.maven.plugin.jira.integration;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;

import net.sigmalab.maven.plugin.jira.JiraUrl;
import net.sigmalab.maven.plugin.jira.client.HttpJiraClient;
import net.sigmalab.maven.plugin.jira.client.JiraException;
import net.sigmalab.maven.plugin.jira.client.JiraIssue;
import net.sigmalab.maven.plugin.jira.client.JiraVersion;

/**
 * A real Jira for the live integration tests: the plugin's client to check results, plus the deletes the plugin
 * never makes, to clean up.
 */
final class LiveJira {

    private final URI root;
    private final String authorization;
    private final HttpJiraClient client;
    private final HttpClient http = HttpClient.newHttpClient();

    private LiveJira(String url, String authorization) {
        this.root = URI.create(JiraUrl.parse(url).root() + "/");
        this.authorization = authorization;
        this.client = new HttpJiraClient(root, authorization, null, null);
    }

    /** Same rules as the plugin: a token with a username is Basic (Cloud API token), a token alone is Bearer. */
    static LiveJira connect(String url, String username, String password, String token) {
        if ( token != null ) {
            return new LiveJira(url, username != null ? HttpJiraClient.basic(username, token) : HttpJiraClient.bearer(token));
        }
        return new LiveJira(url, HttpJiraClient.basic(username, password));
    }

    List<JiraVersion> versions(String projectKey) {
        return client.versions(projectKey);
    }

    /** The first page of a search, on Server or, when the classic search is gone, on Cloud. */
    List<JiraIssue> search(String jql) {
        try {
            return client.searchServer(jql, 0, 100).issues();
        } catch (JiraException e) {
            return client.searchCloud(jql, null, 100).issues();
        }
    }

    void deleteVersion(JiraVersion version) {
        delete(version.self() != null ? version.self() : root.resolve("rest/api/latest/version/" + version.id()));
    }

    void deleteIssue(String key) {
        delete(root.resolve("rest/api/latest/issue/" + URLEncoder.encode(key, StandardCharsets.UTF_8)
                + "?deleteSubtasks=true"));
    }

    private void delete(URI uri) {
        try {
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri).DELETE()
                    .header("Authorization", authorization).build(), HttpResponse.BodyHandlers.ofString());
            if ( response.statusCode() / 100 != 2 ) {
                throw new IllegalStateException("DELETE " + uri + ": HTTP " + response.statusCode());
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException("DELETE " + uri + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        }
    }
}

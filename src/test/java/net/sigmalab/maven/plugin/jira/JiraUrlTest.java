package net.sigmalab.maven.plugin.jira;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.Test;

public class JiraUrlTest {

    private static void check(String url, String root, String key) {
        JiraUrl parsed = JiraUrl.parse(url);
        assertThat(url, parsed.root(), is(root));
        assertThat(url, parsed.projectKey(), is(Optional.ofNullable(key)));
    }

    @Test
    public void siteRoot() {
        check("https://jira.example.com", "https://jira.example.com", null);
        check("https://jira.example.com/", "https://jira.example.com", null);
        check("https://example.com/jira/", "https://example.com/jira", null);
    }

    @Test
    public void browseLinks() {
        check("https://jira.example.com/browse/KEY", "https://jira.example.com", "KEY");
        check("https://example.com/jira/browse/KEY/", "https://example.com/jira", "KEY");
        check("https://jira.example.com/browse/KEY?filter=1", "https://jira.example.com", "KEY");
    }

    @Test
    public void issueLinkGivesItsProject() {
        check("https://jira.example.com/browse/KEY-123", "https://jira.example.com", "KEY");
        check("https://example.com/jira/browse/KEY-123?focusedCommentId=5#c", "https://example.com/jira", "KEY");
    }

    @Test
    public void contextPathThatLooksLikeAProjectPage() {
        check("https://example.com/projects/jira/browse/KEY", "https://example.com/projects/jira", "KEY");
    }

    @Test
    public void serverProjectPages() { // #144
        check("https://jira.example.com/projects/KEY/summary", "https://jira.example.com", "KEY");
        check("https://example.com/jira/projects/KEY/issues/?filter=all", "https://example.com/jira", "KEY");
        check("https://jira.example.com/projects/KEY", "https://jira.example.com", "KEY");
    }

    @Test
    public void cloudProjectPages() {
        check("https://x.atlassian.net/jira/software/projects/KEY/boards/1", "https://x.atlassian.net", "KEY");
        check("https://x.atlassian.net/jira/software/c/projects/KEY/issues", "https://x.atlassian.net", "KEY");
        check("https://x.atlassian.net/jira/core/projects/KEY/board", "https://x.atlassian.net", "KEY");
        check("https://x.atlassian.net/jira/servicedesk/projects/KEY/queues", "https://x.atlassian.net", "KEY");
    }

    @Test
    public void issueLinksAlwaysUseBrowse() {
        assertThat(JiraUrl.parse("https://jira.example.com").issueUrl("KEY-1"), is("https://jira.example.com/browse/KEY-1"));
        assertThat(JiraUrl.parse("https://jira.example.com/projects/KEY/summary").issueUrl("KEY-1"),
                is("https://jira.example.com/browse/KEY-1"));
    }
}

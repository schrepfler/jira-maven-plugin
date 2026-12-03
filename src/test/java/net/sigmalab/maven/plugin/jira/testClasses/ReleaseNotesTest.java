package net.sigmalab.maven.plugin.jira.testClasses;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.maven.plugin.MojoFailureException;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.RestClientException;
import com.atlassian.jira.rest.client.api.SearchRestClient;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.SearchResult;

import io.atlassian.util.concurrent.Promise;
import io.atlassian.util.concurrent.Promises;

import net.sigmalab.maven.plugin.jira.GenerateReleaseNotesMojo;
import net.sigmalab.maven.plugin.jira.formats.Generator;
import net.sigmalab.maven.plugin.jira.formats.HtmlGenerator;
import net.sigmalab.maven.plugin.jira.formats.MarkDownGenerator;
import net.sigmalab.maven.plugin.jira.formats.PlainTextGenerator;

/**
 * Search paging, version handling and output escaping of the release notes.
 */
@RunWith(JUnit4.class)
public class ReleaseNotesTest {

    private static final String URL = "https://jira.example.com/browse/KEY";

    private JiraRestClient client;
    private SearchRestClient searchClient;

    @Before
    public void setUp() {
        client = mock(JiraRestClient.class);
        searchClient = mock(SearchRestClient.class);
        when(client.getSearchClient()).thenReturn(searchClient);
    }

    private static Issue issue(String key, String summary) {
        return new Issue(summary, null, key, null, null, null, null, "description", null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, Collections.emptySet());
    }

    /**
     * Serves {@code total} issues; each call returns at most {@code serverPageCap} of them, like a Jira
     * server that caps maxResults.
     */
    private void serveIssues(int total, int serverPageCap, AtomicReference<String> jqlSeen) {
        when(searchClient.searchJql(anyString(), anyInt(), anyInt(), isNull())).thenAnswer(call -> {
            jqlSeen.set(call.getArgument(0));
            int maxResults = call.getArgument(1);
            int startAt = call.getArgument(2);
            List<Issue> page = new ArrayList<>();
            for ( int i = startAt; i < Math.min(total, startAt + Math.min(maxResults, serverPageCap)); i++ ) {
                page.add(issue("KEY-" + (i + 1), "Issue " + (i + 1)));
            }
            Promise<SearchResult> promise = Promises.promise(new SearchResult(startAt, maxResults, total, page));
            return promise;
        });
    }

    private File generate(GenerateReleaseNotesMojo mojo) throws Exception {
        File target = File.createTempFile("releaseNotes", ".txt");
        target.deleteOnExit();
        mojo.setJiraUser("user");
        mojo.setJiraPassword("password");
        mojo.setJiraURL(URL);
        mojo.setJiraProjectKey("KEY");
        mojo.setJqlTemplate("project = ''{0}'' AND fixVersion = ''{1}''");
        mojo.setFormat("PlainTextGenerator");
        mojo.setTargetFile(target);
        mojo.setJiraRestClient(client);
        mojo.execute();
        return target;
    }

    private static long issueLines(File file) throws Exception {
        return Files.readAllLines(file.toPath(), StandardCharsets.UTF_8).stream().filter(l -> l.startsWith("[KEY-")).count();
    }

    @Test
    public void readsEveryPageWhenTheServerCapsPageSize() throws Exception {
        AtomicReference<String> jql = new AtomicReference<>();
        serveIssues(250, 50, jql);

        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setReleaseVersion("1.0");
        mojo.setMaxIssues(500);

        assertThat(issueLines(generate(mojo)), is(250L));
    }

    @Test
    public void stopsAtMaxIssues() throws Exception {
        AtomicReference<String> jql = new AtomicReference<>();
        serveIssues(250, 50, jql);

        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setReleaseVersion("1.0");
        mojo.setMaxIssues(120);

        assertThat(issueLines(generate(mojo)), is(120L));
    }

    @Test
    public void searchesForTheReleaseVersionWithoutSnapshotSuffix() throws Exception {
        AtomicReference<String> jql = new AtomicReference<>();
        serveIssues(1, 50, jql);

        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setReleaseVersion("2.3.0-SNAPSHOT");
        generate(mojo);

        assertThat(jql.get(), is("project = 'KEY' AND fixVersion = '2.3.0'"));
    }

    @Test
    public void defaultTargetFileMatchesTheFormat() throws Exception {
        AtomicReference<String> jql = new AtomicReference<>();
        serveIssues(1, 50, jql);
        File outputDirectory = Files.createTempDirectory("notes").toFile();

        for ( String[] formatAndFile : new String[][] { { "PlainTextGenerator", "releaseNotes.txt" },
                { "MarkDownGenerator", "releaseNotes.md" }, { "HtmlGenerator", "releaseNotes.html" } } ) {
            GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
            mojo.setJiraUser("user");
            mojo.setJiraPassword("password");
            mojo.setJiraURL(URL);
            mojo.setJiraProjectKey("KEY");
            mojo.setReleaseVersion("1.0");
            mojo.setJqlTemplate("project = ''{0}'' AND fixVersion = ''{1}''");
            mojo.setFormat(formatAndFile[0]);
            mojo.setOutputDirectory(outputDirectory);
            mojo.setJiraRestClient(client);

            mojo.execute();

            assertThat(formatAndFile[1], new File(outputDirectory, formatAndFile[1]).isFile(), is(true));
        }
    }

    // --- Jira Cloud --------------------------------------------------------------------------------

    /** Serves {@code total} issues the way Jira Cloud's /search/jql does: pages linked by nextPageToken. */
    private void serveCloudIssues(int total, int serverPageCap) {
        when(searchClient.enhancedSearchJql(anyString(), anyInt(), isNull(), eq(Collections.singleton("*navigable")), isNull()))
                .thenAnswer(call -> cloudPage(0, call.getArgument(1), total, serverPageCap));
        when(searchClient.enhancedSearchJql(anyString(), anyInt(), anyString(), eq(Collections.singleton("*navigable")), isNull()))
                .thenAnswer(call -> cloudPage(Integer.parseInt(call.getArgument(2)), call.getArgument(1), total, serverPageCap));
    }

    private static Promise<SearchResult> cloudPage(int start, int maxResults, int total, int serverPageCap) {
        int end = Math.min(total, start + Math.min(maxResults, serverPageCap));
        List<Issue> page = new ArrayList<>();
        for ( int i = start; i < end; i++ ) {
            page.add(issue("KEY-" + (i + 1), "Issue " + (i + 1)));
        }
        return Promises.promise(new SearchResult(page, end < total ? String.valueOf(end) : null));
    }

    private static GenerateReleaseNotesMojo cloudMojo(int maxIssues) {
        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setReleaseVersion("1.0");
        mojo.setMaxIssues(maxIssues);
        return mojo;
    }

    private File generateCloud(GenerateReleaseNotesMojo mojo) throws Exception {
        File target = File.createTempFile("releaseNotes", ".txt");
        target.deleteOnExit();
        mojo.setJiraUser("me@example.com");
        mojo.setJiraPersonalAccessToken("api-token");
        mojo.setJiraURL("https://example.atlassian.net/browse/KEY");
        mojo.setJiraProjectKey("KEY");
        mojo.setJqlTemplate("project = ''{0}'' AND fixVersion = ''{1}''");
        mojo.setFormat("PlainTextGenerator");
        mojo.setTargetFile(target);
        mojo.setJiraRestClient(client);
        mojo.execute();
        return target;
    }

    @Test
    public void cloudSearchFollowsPageTokens() throws Exception {
        serveCloudIssues(230, 50);

        assertThat(issueLines(generateCloud(cloudMojo(500))), is(230L));
        verify(searchClient, never()).searchJql(anyString(), anyInt(), anyInt(), isNull());
    }

    @Test
    public void cloudSearchStopsAtMaxIssues() throws Exception {
        serveCloudIssues(230, 50);

        assertThat(issueLines(generateCloud(cloudMojo(75))), is(75L));
    }

    @Test
    public void removedClassicSearchExplainsJiraDeployment() throws Exception {
        when(searchClient.searchJql(anyString(), anyInt(), anyInt(), isNull()))
                .thenThrow(new RestClientException(new RuntimeException("The requested API has been removed. "
                        + "Please migrate to the /rest/api/3/search/jql API."), 410));

        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setReleaseVersion("1.0");
        try {
            generate(mojo); // custom-domain URL: auto detection says Server
            fail("Expected the build to fail");
        } catch (MojoFailureException e) {
            assertThat(e.getMessage(), containsString("<jiraDeployment>cloud</jiraDeployment>"));
        }
    }

    @Test
    public void detectsJiraCloudHosts() {
        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();

        mojo.setJiraURL("https://example.atlassian.net/browse/KEY");
        assertTrue(mojo.isJiraCloud());
        mojo.setJiraURL("https://legacy.jira.com");
        assertTrue(mojo.isJiraCloud());
        mojo.setJiraURL("https://jira.example.com/browse/KEY");
        assertFalse(mojo.isJiraCloud());

        mojo.setJiraDeployment("cloud");
        assertTrue(mojo.isJiraCloud());
        mojo.setJiraURL("https://example.atlassian.net");
        mojo.setJiraDeployment("server");
        assertFalse(mojo.isJiraCloud());
    }

    // --- formatting -----------------------------------------------------------------------------

    private static String render(Generator generator) {
        StringWriter out = new StringWriter();
        try ( PrintWriter writer = new PrintWriter(out) ) {
            generator.output(writer);
        }
        return out.toString();
    }

    private List<Issue> trickyIssue() {
        return Collections.singletonList(issue("KEY-1", "Fix <script> & \"quotes\" | pipes\nand lines"));
    }

    @Test
    public void htmlEscapesIssueText() {
        String html = render(new HtmlGenerator(client, trickyIssue(), URL, "<b>Before</b>", null));

        assertThat(html, containsString("<td>Fix &lt;script&gt; &amp; &quot;quotes&quot; | pipes\nand lines</td>"));
        assertThat(html, not(containsString("<script>")));
        // beforeText is configuration, not Jira data, so its markup is kept.
        assertThat(html, containsString("<p><b>Before</b></p>"));
    }

    @Test
    public void markdownKeepsSummaryInOneCell() {
        String md = render(new MarkDownGenerator(client, trickyIssue(), URL, null, null));

        assertThat(md, containsString("| [KEY-1](https://jira.example.com/browse/KEY-1) | Fix <script> & \"quotes\" \\| pipes and lines |"));
    }

    @Test
    public void blankBeforeAndAfterTextAreLeftOut() {
        String text = render(new PlainTextGenerator(client, trickyIssue(), URL, "", "   "));

        assertThat(text, not(containsString("null")));
        assertThat(text, not(containsString("=====")));
    }

    @Test
    public void issueWithoutSummaryRendersEmpty() {
        List<Issue> issues = Collections.singletonList(issue("KEY-9", null));

        assertThat(render(new PlainTextGenerator(client, issues, URL, null, null)), containsString("[KEY-9]\t" + System.lineSeparator()));
        assertThat(render(new HtmlGenerator(client, issues, URL, null, null)), not(containsString("null")));
    }
}

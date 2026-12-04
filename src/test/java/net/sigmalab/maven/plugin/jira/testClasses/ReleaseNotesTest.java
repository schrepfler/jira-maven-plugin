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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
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

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import net.sigmalab.maven.plugin.jira.client.JiraClient;
import net.sigmalab.maven.plugin.jira.client.JiraException;
import net.sigmalab.maven.plugin.jira.client.JiraIssue;
import net.sigmalab.maven.plugin.jira.client.SearchPage;

import net.sigmalab.maven.plugin.jira.GenerateReleaseNotesMojo;
import net.sigmalab.maven.plugin.jira.formats.Generator;
import net.sigmalab.maven.plugin.jira.formats.HtmlGenerator;
import net.sigmalab.maven.plugin.jira.formats.MarkDownGenerator;
import net.sigmalab.maven.plugin.jira.formats.PlainTextGenerator;

/**
 * Search paging, version handling and output escaping of the release notes.
 */
public class ReleaseNotesTest {

    private static final String URL = "https://jira.example.com/browse/KEY";

    private JiraClient client;

    @BeforeEach
    public void setUp() {
        client = mock(JiraClient.class);
    }

    private static JiraIssue issue(String key, String summary) {
        return JiraIssue.of(key, summary);
    }

    /**
     * Serves {@code total} issues; each call returns at most {@code serverPageCap} of them, like a Jira
     * server that caps maxResults.
     */
    private void serveIssues(int total, int serverPageCap, AtomicReference<String> jqlSeen) {
        when(client.searchServer(anyString(), anyInt(), anyInt())).thenAnswer(call -> {
            jqlSeen.set(call.getArgument(0));
            int startAt = call.getArgument(1);
            int maxResults = call.getArgument(2);
            List<JiraIssue> page = new ArrayList<>();
            for ( int i = startAt; i < Math.min(total, startAt + Math.min(maxResults, serverPageCap)); i++ ) {
                page.add(issue("KEY-" + (i + 1), "Issue " + (i + 1)));
            }
            return new SearchPage(page, total, null);
        });
    }

    private File generate(GenerateReleaseNotesMojo mojo) throws Exception {
        return generate(mojo, "PlainTextGenerator");
    }

    private File generate(GenerateReleaseNotesMojo mojo, String format) throws Exception {
        File target = File.createTempFile("releaseNotes", ".txt");
        target.deleteOnExit();
        return generate(mojo, format, target);
    }

    private File generate(GenerateReleaseNotesMojo mojo, String format, File target) throws Exception {
        mojo.setJiraUser("user");
        mojo.setJiraPassword("password");
        mojo.setJiraURL(URL);
        mojo.setJiraProjectKey("KEY");
        mojo.setJqlTemplate("project = ''{0}'' AND fixVersion = ''{1}''");
        mojo.setFormat(format);
        mojo.setTargetFile(target);
        mojo.setJiraClient(client);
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
            mojo.setJiraClient(client);

            mojo.execute();

            assertThat(formatAndFile[1], new File(outputDirectory, formatAndFile[1]).isFile(), is(true));
        }
    }

    // --- Jira Cloud --------------------------------------------------------------------------------

    /** Serves {@code total} issues the way Jira Cloud's /search/jql does: pages linked by nextPageToken. */
    private void serveCloudIssues(int total, int serverPageCap) {
        when(client.searchCloud(anyString(), isNull(), anyInt()))
                .thenAnswer(call -> cloudPage(0, call.getArgument(2), total, serverPageCap));
        when(client.searchCloud(anyString(), anyString(), anyInt()))
                .thenAnswer(call -> cloudPage(Integer.parseInt(call.getArgument(1)), call.getArgument(2), total, serverPageCap));
    }

    private static SearchPage cloudPage(int start, int maxResults, int total, int serverPageCap) {
        int end = Math.min(total, start + Math.min(maxResults, serverPageCap));
        List<JiraIssue> page = new ArrayList<>();
        for ( int i = start; i < end; i++ ) {
            page.add(issue("KEY-" + (i + 1), "Issue " + (i + 1)));
        }
        return new SearchPage(page, null, end < total ? String.valueOf(end) : null);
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
        mojo.setJiraClient(client);
        mojo.execute();
        return target;
    }

    @Test
    public void cloudSearchFollowsPageTokens() throws Exception {
        serveCloudIssues(230, 50);

        assertThat(issueLines(generateCloud(cloudMojo(500))), is(230L));
        verify(client, never()).searchServer(anyString(), anyInt(), anyInt());
    }

    @Test
    public void cloudSearchStopsAtMaxIssues() throws Exception {
        serveCloudIssues(230, 50);

        assertThat(issueLines(generateCloud(cloudMojo(75))), is(75L));
    }

    private void classicSearchRemoved() {
        when(client.searchServer(anyString(), anyInt(), anyInt()))
                .thenThrow(new JiraException(410, "The requested API has been removed. "
                        + "Please migrate to the /rest/api/3/search/jql API."));
    }

    @Test
    public void cloudOnACustomDomainIsDetected() throws Exception {
        classicSearchRemoved();
        serveCloudIssues(120, 50);

        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setReleaseVersion("1.0");

        // custom-domain URL: auto first says Server, then Jira's answer shows it is Cloud
        assertThat(issueLines(generate(mojo)), is(120L));
        assertTrue(mojo.isJiraCloud());
    }

    @Test
    public void removedClassicSearchExplainsJiraDeployment() throws Exception {
        classicSearchRemoved();

        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setReleaseVersion("1.0");
        mojo.setJiraDeployment("server");
        try {
            generate(mojo);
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

    private List<JiraIssue> trickyIssue() {
        return Collections.singletonList(issue("KEY-1", "Fix <script> & \"quotes\" | pipes\nand lines"));
    }

    @Test
    public void htmlEscapesIssueText() {
        String html = render(new HtmlGenerator(trickyIssue(), URL, "<b>Before</b>", null));

        assertThat(html, containsString("<td>Fix &lt;script&gt; &amp; &quot;quotes&quot; | pipes\nand lines</td>"));
        assertThat(html, not(containsString("<script>")));
        // beforeText is configuration, not Jira data, so its markup is kept.
        assertThat(html, containsString("<p><b>Before</b></p>"));
    }

    @Test
    public void markdownKeepsSummaryInOneCell() {
        String md = render(new MarkDownGenerator(trickyIssue(), URL, null, null));

        assertThat(md, containsString("| [KEY-1](https://jira.example.com/browse/KEY-1) | Fix <script> & \"quotes\" \\| pipes and lines |"));
    }

    @Test
    public void blankBeforeAndAfterTextAreLeftOut() {
        String text = render(new PlainTextGenerator(trickyIssue(), URL, "", "   "));

        assertThat(text, not(containsString("null")));
        assertThat(text, not(containsString("=====")));
    }

    @Test
    public void issueWithoutSummaryRendersEmpty() {
        List<JiraIssue> issues = Collections.singletonList(issue("KEY-9", null));

        assertThat(render(new PlainTextGenerator(issues, URL, null, null)), containsString("[KEY-9]\t" + System.lineSeparator()));
        assertThat(render(new HtmlGenerator(issues, URL, null, null)), not(containsString("null")));
    }

    // --- custom formats -------------------------------------------------------------------------

    /** A custom format written for 0.14: the constructor takes the issues, not a Jira client. */
    public static class CustomFormat extends PlainTextGenerator {
        public CustomFormat(Iterable<JiraIssue> issues, String jiraUrl, String beforeText, String afterText) {
            super(issues, jiraUrl, beforeText, afterText);
        }

        @Override
        public String addHeader() {
            return "CUSTOM" + System.lineSeparator();
        }
    }

    /** A custom format written for 0.13 or earlier, whose constructor took the Atlassian client first. */
    public static class OldFormat extends PlainTextGenerator {
        public OldFormat(Object jiraRestClient, Iterable<JiraIssue> issues, String jiraUrl, String beforeText,
                String afterText) {
            super(issues, jiraUrl, beforeText, afterText);
        }
    }

    @Test
    public void customFormatClass() throws Exception {
        serveIssues(2, 50, new AtomicReference<>());
        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setReleaseVersion("1.0");
        File target = generate(mojo, CustomFormat.class.getName());

        List<String> lines = Files.readAllLines(target.toPath(), StandardCharsets.UTF_8);
        assertThat(lines.get(0), is("CUSTOM"));
        assertThat(issueLines(target), is(2L));
    }

    @Test
    public void formatWithTheOldConstructorExplainsTheChange() throws Exception {
        serveIssues(2, 50, new AtomicReference<>());
        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setReleaseVersion("1.0");
        try {
            generate(mojo, OldFormat.class.getName());
            fail("Expected the build to fail");
        } catch (MojoFailureException | MojoExecutionException e) {
            assertThat(e.getMessage(), containsString("has no constructor (Iterable<JiraIssue> issues, String jiraUrl, "
                    + "String beforeText, String afterText)"));
        }
    }

    /** A custom format that breaks while writing. */
    public static class FailingFormat extends PlainTextGenerator {
        public FailingFormat(Iterable<JiraIssue> issues, String jiraUrl, String beforeText, String afterText) {
            super(issues, jiraUrl, beforeText, afterText);
        }

        @Override
        public String addRow(JiraIssue issue) {
            throw new IllegalStateException("boom");
        }
    }

    @Test
    public void formatThatCannotBeUsedLeavesTheExistingFileAlone() throws Exception {
        serveIssues(2, 50, new AtomicReference<>());
        File target = File.createTempFile("releaseNotes", ".txt");
        target.deleteOnExit();

        for ( String format : List.of("com.example.NoSuchFormat", OldFormat.class.getName(), String.class.getName(),
                FailingFormat.class.getName()) ) {
            Files.write(target.toPath(), "previous notes".getBytes(StandardCharsets.UTF_8));
            GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
            mojo.setReleaseVersion("1.0");
            try {
                generate(mojo, format, target);
                fail("Expected the build to fail for " + format);
            } catch (MojoFailureException e) {
                assertThat(e.getMessage(), containsString("Unable to generate release notes"));
            }
            assertThat(format, new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8), is("previous notes"));
        }
    }

    @Test
    public void classThatIsNotAFormatSaysSo() throws Exception {
        serveIssues(2, 50, new AtomicReference<>());
        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setReleaseVersion("1.0");
        try {
            generate(mojo, String.class.getName());
            fail("Expected the build to fail");
        } catch (MojoFailureException e) {
            assertThat(e.getMessage(), containsString("[java.lang.String] is not a release-note format"));
            assertThat(e.getMessage(), not(containsString("Jira request failed")));
        }
    }

    @Test
    public void markdownBeforeTextIsNotAHeading() {
        String md = render(new MarkDownGenerator(trickyIssue(), URL, "Before", "After")).replace("\r\n", "\n");

        // "Before" directly above "---" would be a heading.
        assertThat(md, containsString("Before\n\n---\n\n| ISSUE KEY"));
        assertThat(md, containsString("|\n\n---\n\nAfter"));
    }

    @Test
    public void htmlDeclaresItsCharset() {
        assertThat(render(new HtmlGenerator(trickyIssue(), URL, null, null)),
                containsString("<meta charset=\"utf-8\">"));
    }
}

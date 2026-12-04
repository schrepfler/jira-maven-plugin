package net.sigmalab.maven.plugin.jira.testClasses;

import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import net.sigmalab.maven.plugin.jira.ReleaseVersionMojo;
import net.sigmalab.maven.plugin.jira.client.JiraClient;
import net.sigmalab.maven.plugin.jira.client.JiraVersion;
import net.sigmalab.maven.plugin.jira.client.SearchPage;

/**
 * JUnit test cases for ReleaseVersionMojo
 * 
 * @author george
 * @author dgrierso
 */
public class ReleaseVersionMojoTest {

    private static final String TESTKEY = "TESTKEY";

    private static JiraVersion version(long id, String name, boolean released) {
        return new JiraVersion(id, name, "Release " + name, released, false, LocalDate.now(), null);
    }

    private static final List<JiraVersion> VERSIONS = List.of(version(4, "3.1", true), version(3, "3.0", false),
            version(2, "2.0", false), version(1, "1.0", false));

    private ReleaseVersionMojo jiraVersionMojo;
    private JiraClient client;

    @BeforeEach
    public void setUp() {
        jiraVersionMojo = new ReleaseVersionMojo();
        jiraVersionMojo.setJiraUser("user");
        jiraVersionMojo.setJiraPassword("password");
        jiraVersionMojo.setJiraProjectKey(TESTKEY);
        jiraVersionMojo.setJiraURL("http://localhost/jira/browse/" + TESTKEY);

        client = mock(JiraClient.class);
        when(client.versions(TESTKEY)).thenReturn(VERSIONS);
        when(client.searchServer(anyString(), anyInt(), anyInt())).thenReturn(new SearchPage(List.of(), 0, null));
        when(client.releaseVersion(eq(TESTKEY), any(JiraVersion.class), any(LocalDate.class)))
                .thenReturn(version(3, "3.0", true));
        jiraVersionMojo.setJiraClient(client);
    }

    @Test
    public void testLatestVersionInfo() {
        JiraVersion actual = jiraVersionMojo.calculateLatestReleaseVersion(VERSIONS);
        assertThat(actual.name(), is(equalTo("3.0")));
    }

    @Test
    public void testExecuteWithSnapshotVersionReleasesMatchingJiraVersion() throws Exception {
        jiraVersionMojo.setReleaseVersion("3.0-SNAPSHOT");

        jiraVersionMojo.execute();

        verify(client).releaseVersion(TESTKEY, VERSIONS.get(1), LocalDate.now());
    }

    @Test
    public void testExecuteWithReleaseVersion() throws Exception {
        jiraVersionMojo.setReleaseVersion("3.0");

        jiraVersionMojo.execute();

        verify(client).releaseVersion(TESTKEY, VERSIONS.get(1), LocalDate.now());
    }

    @Test
    public void alreadyReleasedVersionIsLeftAlone() throws Exception {
        jiraVersionMojo.setReleaseVersion("3.1");
        jiraVersionMojo.setUnresolvedIssues("move");

        jiraVersionMojo.execute();

        verify(client, never()).releaseVersion(anyString(), any(JiraVersion.class), any(LocalDate.class));
        verify(client, never()).searchServer(anyString(), anyInt(), anyInt());
        verify(client, never()).setFixVersions(anyString(), any());
    }

    @Test
    public void autoDiscoverSkipsArchivedVersions() {
        JiraVersion archived = new JiraVersion(9L, "0.9", null, false, true, null, null);

        JiraVersion actual = jiraVersionMojo.calculateLatestReleaseVersion(List.of(archived, VERSIONS.get(0), VERSIONS.get(2)));

        assertThat(actual.name(), is(equalTo("2.0")));
    }

    @Test
    public void versionWithoutAnIdIsSearchedByName() throws Exception {
        JiraVersion noId = new JiraVersion(null, "9.0 \"beta\"", null, false, false, null, null);
        when(client.versions(TESTKEY)).thenReturn(List.of(noId));
        when(client.releaseVersion(eq(TESTKEY), any(JiraVersion.class), any(LocalDate.class))).thenReturn(noId);
        jiraVersionMojo.setReleaseVersion("9.0 \"beta\"");

        jiraVersionMojo.execute();

        // Never "fixVersion = null", which would match issues without a fix version.
        verify(client).searchServer(eq("project = \"TESTKEY\" AND fixVersion = \"9.0 \\\"beta\\\"\" AND resolution IS EMPTY"),
                anyInt(), anyInt());
    }
}

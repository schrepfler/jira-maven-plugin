package net.sigmalab.maven.plugin.jira.testClasses;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;

import java.time.LocalDate;
import java.util.List;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import net.sigmalab.maven.plugin.jira.CreateNewVersionMojo;
import net.sigmalab.maven.plugin.jira.client.JiraClient;
import net.sigmalab.maven.plugin.jira.client.JiraException;
import net.sigmalab.maven.plugin.jira.client.JiraVersion;

/**
 * JUnit test case for CreateNewVersionMojo
 *
 * @author george
 * @author dgrierso
 */
public class CreateNewVersionMojoTest {

    private static JiraVersion version(String name) {
        return new JiraVersion(1L, name, "Release " + name, false, false, LocalDate.now(), null);
    }

    private static final List<JiraVersion> VERSIONS = List.of(version("3.1"), version("3.0"), version("2.0"),
            version("1.0"));

    private CreateNewVersionMojo jiraVersionMojo;
    private JiraClient client;

    @BeforeEach
    public void setUp() {
        jiraVersionMojo = new CreateNewVersionMojo();
        jiraVersionMojo.setJiraUser("user");
        jiraVersionMojo.setJiraPassword("password");
        jiraVersionMojo.setJiraProjectKey("KEY");
        jiraVersionMojo.setJiraURL("http://localhost/jira/browse/KEY");

        client = mock(JiraClient.class);
        when(client.versions("KEY")).thenReturn(VERSIONS);
        when(client.createVersion(eq("KEY"), anyString(), isNull(), any())).thenAnswer(call -> version(call.getArgument(1)));
        jiraVersionMojo.setJiraClient(client);
    }

    @Test
    public void testExecuteWithNewDevVersion() throws MojoExecutionException, MojoFailureException {
        jiraVersionMojo.setDevelopmentVersion("v4.0");

        jiraVersionMojo.execute();

        verify(client).createVersion("KEY", "v4.0", null, LocalDate.now());
    }

    @Test
    public void testExecuteWithNewDevVersionIncludingQualifierAndSnapshot() throws MojoExecutionException, MojoFailureException {
        jiraVersionMojo.setDevelopmentVersion("5.0-beta-2-SNAPSHOT");

        jiraVersionMojo.execute();

        verify(client).createVersion("KEY", "5.0-beta-2", null, LocalDate.now());
    }

    @Test
    public void testExecuteWithNewDevVersionAndUseFinalNameForVersionSetToTrue() throws MojoExecutionException, MojoFailureException {
        jiraVersionMojo.setDevelopmentVersion("5.0-beta-2-SNAPSHOT");
        jiraVersionMojo.setFinalNameUsedForVersion(true);
        jiraVersionMojo.setFinalName("my-component-5.0-beta-2-SNAPSHOT");

        jiraVersionMojo.execute();

        verify(client).createVersion("KEY", "my-component-5.0-beta-2", null, LocalDate.now());
    }

    @Test
    public void testExecuteWithExistentDevVersion() throws MojoExecutionException, MojoFailureException {
        jiraVersionMojo.setDevelopmentVersion("2.0");

        jiraVersionMojo.execute();

        verify(client, never()).createVersion(anyString(), anyString(), any(), any());
    }

    @Test
    public void testExecuteWithPersonalAccessToken() throws MojoExecutionException, MojoFailureException {
        jiraVersionMojo.setDevelopmentVersion("2.0");
        jiraVersionMojo.setFinalName("my-component-6.0");
        // Clear password since we're using PAT authentication
        jiraVersionMojo.setJiraPassword(null);
        jiraVersionMojo.setJiraPersonalAccessToken("PATTOKEN");

        jiraVersionMojo.execute();
    }

    @Test
    public void startDateNoneLeavesItEmpty() throws MojoExecutionException, MojoFailureException {
        jiraVersionMojo.setDevelopmentVersion("4.0-SNAPSHOT");
        jiraVersionMojo.setVersionStartDate("none");

        jiraVersionMojo.execute();

        verify(client).createVersion("KEY", "4.0", null, null);
    }

    @Test
    public void startDateRefusedByJiraCreatesTheVersionWithoutIt() throws MojoExecutionException, MojoFailureException {
        jiraVersionMojo.setDevelopmentVersion("4.0-SNAPSHOT");
        when(client.createVersion("KEY", "4.0", null, LocalDate.now()))
                .thenThrow(new JiraException(400, "Unrecognized field \"startDate\""));

        jiraVersionMojo.execute();

        verify(client).createVersion("KEY", "4.0", null, null);
    }

    @Test
    public void otherErrorsAreNotRetried() {
        jiraVersionMojo.setDevelopmentVersion("4.0-SNAPSHOT");
        when(client.createVersion("KEY", "4.0", null, LocalDate.now())).thenThrow(new JiraException(403, "Forbidden"));

        assertThrows(MojoExecutionException.class, jiraVersionMojo::execute);

        verify(client, never()).createVersion("KEY", "4.0", null, null);
    }

    @Test
    public void startDateAsIsoDate() throws MojoExecutionException, MojoFailureException {
        jiraVersionMojo.setDevelopmentVersion("4.0-SNAPSHOT");
        jiraVersionMojo.setVersionStartDate(" 2026-12-01 ");

        jiraVersionMojo.execute();

        verify(client).createVersion("KEY", "4.0", null, LocalDate.of(2026, 12, 1));
    }

    @Test
    public void invalidStartDateFailsBeforeJiraIsContacted() {
        jiraVersionMojo.setDevelopmentVersion("4.0-SNAPSHOT");
        jiraVersionMojo.setVersionStartDate("01/12/2026");

        MojoFailureException e = assertThrows(MojoFailureException.class, jiraVersionMojo::execute);

        assertThat(e.getMessage(), containsString("versionStartDate"));
        verify(client, never()).versions(anyString());
    }
}

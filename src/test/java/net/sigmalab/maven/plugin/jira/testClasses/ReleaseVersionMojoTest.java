package net.sigmalab.maven.plugin.jira.testClasses;

import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;

import java.net.URI;
import java.util.Arrays;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.atlassian.util.concurrent.Promise;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.ProjectRestClient;
import com.atlassian.jira.rest.client.api.VersionRestClient;
import com.atlassian.jira.rest.client.api.domain.Project;
import com.atlassian.jira.rest.client.api.domain.Version;
import com.atlassian.jira.rest.client.api.domain.input.VersionInput;

import net.sigmalab.maven.plugin.jira.ReleaseVersionMojo;

/**
 * JUnit test cases for ReleaseVersionMojo
 * 
 * @author george
 * @author dgrierso
 * 
 */
public class ReleaseVersionMojoTest {
    
    private static String TESTKEY = "TESTKEY";

    // Latest version is released.
    private static final Version[] VERSION_ARRAY = new Version[] { new Version(null, null, "3.1", "Release 3.1 (Delta)", false, true, LocalDate.now()),
                                                                  new Version(null, null, "3.0", "Release 3.0 (Gamma)", false, false, LocalDate.now()),
                                                                  new Version(null, null, "2.0", "Release 2.0 (Beta)",  false, false, LocalDate.now()),
                                                                  new Version(null, null, "1.0", "Release 1.0 (Alpha)", false, false, LocalDate.now()) };
    
    private static final Iterable<Version> VERSIONS = Arrays.asList(VERSION_ARRAY);

    private static final LocalDate RELEASE_TIME = LocalDate.now();
    private static final Version RELEASED_VERSION = new Version(null, null, "3.0", "Release 3.0 (Gamma)", false, true, RELEASE_TIME);

	
	private ReleaseVersionMojo jiraVersionMojo;

	/**
	 * @throws java.lang.Exception
	 */
	@BeforeEach
	public void setUp() {
		this.jiraVersionMojo = new ReleaseVersionMojo();
		// These tests mock no search client: the unresolved-issues check has its own WireMock tests.
		this.jiraVersionMojo.setUnresolvedIssues("ignore");
		
		jiraVersionMojo.setJiraUser("user");
		jiraVersionMojo.setJiraPassword("password");
		jiraVersionMojo.setJiraProjectKey(TESTKEY);
		jiraVersionMojo.setJiraURL("http://localhost/jira/browse/" + jiraVersionMojo.getJiraProjectKey());

		JiraRestClient mockJiraRestClient = Mockito.mock(JiraRestClient.class);
		
		VersionRestClient mockVersionClient = Mockito.mock(VersionRestClient.class);
		Mockito.when(mockJiraRestClient.getVersionRestClient()).thenReturn(mockVersionClient);
		
		ProjectRestClient mockProjectClient = Mockito.mock(ProjectRestClient.class);
		Mockito.when(mockJiraRestClient.getProjectClient()).thenReturn(mockProjectClient);
		
		@SuppressWarnings("unchecked")
        Promise<Project> mockProjectPromise = (Promise<Project>) Mockito.mock(Promise.class);
		Mockito.when(mockProjectClient.getProject(jiraVersionMojo.getJiraProjectKey())).thenReturn(mockProjectPromise);
		
		Project mockProject = Mockito.mock(Project.class);
		Mockito.when(mockProjectPromise.claim()).thenReturn(mockProject);
		Mockito.when(mockProject.getVersions()).thenReturn(VERSIONS);
		
		@SuppressWarnings("unchecked")
        Promise<Version> mockVersionPromise = (Promise<Version>) Mockito.mock(Promise.class);
		Mockito.when(mockVersionClient.updateVersion((URI) any(), any(VersionInput.class))).thenReturn(mockVersionPromise);
		Mockito.when(mockVersionPromise.claim()).thenReturn(RELEASED_VERSION);
        
		jiraVersionMojo.setJiraRestClient(mockJiraRestClient);
	}

	@Test
	public void testLatestVersionInfo() {
		final String expected = "3.0";

		Version actual = jiraVersionMojo.calculateLatestReleaseVersion(VERSIONS);
		assertThat(actual.getName(), is(equalTo(expected)));
	}

	@Test
	public void testExecuteWithSnapshotVersionReleasesMatchingJiraVersion() throws Exception {
		jiraVersionMojo.setReleaseVersion("3.0-SNAPSHOT");

		jiraVersionMojo.execute();
	}

	@Test
	public void testExecuteWithReleaseVersion() {
		try {
			jiraVersionMojo.setReleaseVersion("3.0");

			jiraVersionMojo.execute();
		}
		catch ( MojoFailureException | MojoExecutionException e) {
			fail("Exception occurred");
		}
	}
}

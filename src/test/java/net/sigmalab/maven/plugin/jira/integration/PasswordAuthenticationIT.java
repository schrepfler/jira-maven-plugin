package net.sigmalab.maven.plugin.jira.integration;

import java.util.List;
import net.sigmalab.maven.plugin.jira.client.JiraIssue;
import net.sigmalab.maven.plugin.jira.client.JiraVersion;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.MatcherAssert.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;


import net.sigmalab.maven.plugin.jira.CreateNewVersionMojo;

import java.net.URI;

/**
 * Integration test that specifically tests password-based authentication.
 * This test will be skipped if JIRA_PASSWORD is not set.
 */
public class PasswordAuthenticationIT {
    
    private static final String TEST_VERSION_PREFIX = "PasswordAuth-Test-";
    
    protected static String JIRA_URL;
    protected static String JIRA_USERNAME;
    protected static String JIRA_PASSWORD;
    protected static String JIRA_PROJECT_KEY;
    
    protected LiveJira jira;
    protected List<JiraVersion> jiraVersions;
    
    @BeforeAll
    public static void setupEnvironment() {
        // Load from system properties or environment variables
        JIRA_URL = LiveJiraSettings.setting("jira.url", "JIRA_URL");
        JIRA_USERNAME = LiveJiraSettings.setting("jira.username", "JIRA_USERNAME");
        JIRA_PASSWORD = LiveJiraSettings.setting("jira.password", "JIRA_PASSWORD");
        JIRA_PROJECT_KEY = LiveJiraSettings.setting("jira.projectKey", "JIRA_PROJECT_KEY");
        
        // Skip test if password authentication is not configured
        assumeTrue(JIRA_URL != null && JIRA_PROJECT_KEY != null && 
            JIRA_USERNAME != null && JIRA_PASSWORD != null, "Password authentication not configured, skipping test");
    }
    
    @BeforeEach
    public void setUp() throws Exception {
        // Create Jira client with password authentication
        jira = LiveJira.connect(JIRA_URL, JIRA_USERNAME, JIRA_PASSWORD, null);

        jiraVersions = jira.versions(JIRA_PROJECT_KEY);
    }
    
    @AfterEach
    public void tearDown() {
        // Clean up test versions
        if (jira != null && jiraVersions != null) {
            for (JiraVersion version : jira.versions(JIRA_PROJECT_KEY)) {
                if (version.name().startsWith(TEST_VERSION_PREFIX)) {
                    try {
                        jira.deleteVersion(version);
                    } catch (RuntimeException e) {
                        System.err.println("Failed to clean up " + version.name() + ": " + e.getMessage());
                    }
                }
            }
        }
    }
    
    @Test
    public void testPasswordAuthentication() throws Exception {
        // Create a unique version name for this test
        String versionName = TEST_VERSION_PREFIX + System.currentTimeMillis();
        
        // Setup the mojo with password authentication
        CreateNewVersionMojo mojo = new CreateNewVersionMojo();
        mojo.setJiraURL(JIRA_URL);
        mojo.setJiraUser(JIRA_USERNAME);
        mojo.setJiraPassword(JIRA_PASSWORD);
        mojo.setJiraProjectKey(JIRA_PROJECT_KEY);
        mojo.setDevelopmentVersion(versionName);
        
        // Execute the mojo
        mojo.execute();
        
        // Refresh project data to get updated versions
        jiraVersions = jira.versions(JIRA_PROJECT_KEY);
        
        // Verify the version was created
        boolean versionExists = false;
        for (JiraVersion version : jiraVersions) {
            if (version.name().equals(versionName)) {
                versionExists = true;
                break;
            }
        }
        
        assertThat("Version should have been created using password authentication", versionExists, is(true));
    }
}
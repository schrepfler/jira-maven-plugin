package net.sigmalab.maven.plugin.jira.integration;

import java.util.List;
import net.sigmalab.maven.plugin.jira.client.JiraIssue;
import net.sigmalab.maven.plugin.jira.client.JiraVersion;

import org.junit.jupiter.api.AfterEach;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;

import java.net.URI;
import java.net.URISyntaxException;


public abstract class AbstractJiraIntegrationTest {
    
    protected static String JIRA_URL;
    protected static String JIRA_USERNAME;
    protected static String JIRA_PASSWORD;
    protected static String JIRA_PAT;
    protected static String JIRA_PROJECT_KEY;
    
    protected LiveJira jira;
    protected List<JiraVersion> jiraVersions;
    
    @BeforeAll
    public static void setupEnvironment() {
        // Load from system properties or environment variables
        JIRA_URL = LiveJiraSettings.setting("jira.url", "JIRA_URL");
        JIRA_USERNAME = LiveJiraSettings.setting("jira.username", "JIRA_USERNAME");
        JIRA_PASSWORD = LiveJiraSettings.setting("jira.password", "JIRA_PASSWORD");
        JIRA_PAT = LiveJiraSettings.setting("jira.pat", "JIRA_PAT");
        JIRA_PROJECT_KEY = LiveJiraSettings.setting("jira.projectKey", "JIRA_PROJECT_KEY");
        
        // Debug output
        System.out.println("=== Integration Test Configuration ===");
        System.out.println("JIRA_URL: " + (JIRA_URL != null ? JIRA_URL : "NOT SET"));
        System.out.println("JIRA_USERNAME: " + (JIRA_USERNAME != null ? JIRA_USERNAME : "NOT SET"));
        System.out.println("JIRA_PASSWORD: " + (JIRA_PASSWORD != null ? "***" : "NOT SET"));
        System.out.println("JIRA_PAT: " + (JIRA_PAT != null ? "***" : "NOT SET"));
        System.out.println("JIRA_PROJECT_KEY: " + (JIRA_PROJECT_KEY != null ? JIRA_PROJECT_KEY : "NOT SET"));
        System.out.println("=====================================");
        
        // Check basic required configuration
        assumeTrue(JIRA_URL != null,
            "Integration tests require JIRA URL. Set -Djira.url=... or JIRA_URL environment variable");
        assumeTrue(JIRA_PROJECT_KEY != null,
            "Integration tests require JIRA Project Key. Set -Djira.projectKey=... or JIRA_PROJECT_KEY environment variable");
        
        // Check authentication configuration (related params bundled together)
        // Check for both null and empty string
        boolean hasPassword = JIRA_PASSWORD != null && !JIRA_PASSWORD.trim().isEmpty();
        boolean hasPAT = JIRA_PAT != null && !JIRA_PAT.trim().isEmpty();
        boolean hasBothAuth = hasPassword && hasPAT;
        boolean hasEitherAuth = hasPassword || hasPAT;
        
        assumeFalse(hasBothAuth, "Integration tests require only ONE authentication method. Provide either password OR PAT, not both");
        
        assumeTrue(hasEitherAuth, "Integration tests require authentication. Provide either -Djira.password=... or -Djira.pat=...");
        
        // Username is always required (for both password and PAT authentication)
        assumeTrue(JIRA_USERNAME != null,
            "Integration tests require JIRA username. Set -Djira.username=... or JIRA_USERNAME environment variable");
    }
    
    @BeforeEach
    public void setUp() throws Exception {
        // Create Jira client
        jira = LiveJira.connect(JIRA_URL, JIRA_USERNAME, JIRA_PASSWORD, JIRA_PAT);

        jiraVersions = jira.versions(JIRA_PROJECT_KEY);
    }
    
    @AfterEach
    public void tearDown() {
        jira = null;
    }
    
    // Helper methods for test cleanup
    protected void cleanupTestVersions(String versionPrefix) {
        if (jira == null) {
            return;
        }
        
        try {
            for (JiraVersion version : jira.versions(JIRA_PROJECT_KEY)) {
                if (version.name().startsWith(versionPrefix)) {
                    try {
                        jira.deleteVersion(version);
                        System.out.println("Cleaned up test version: " + version.name());
                    } catch (Exception e) {
                        System.err.println("Failed to cleanup version " + version.name() + ": " + e.getMessage());
                        // Continue with other versions
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Error during version cleanup: " + e.getMessage());
        }
    }
    
    protected void cleanupTestIssues(String summaryPrefix) {
        try {
            String jql = "project = " + JIRA_PROJECT_KEY + " AND summary ~ \"" + summaryPrefix + "\"";
            for (JiraIssue issue : jira.search(jql)) {
                try {
                    jira.deleteIssue(issue.key());
                    System.out.println("Cleaned up test issue: " + issue.key());
                } catch (Exception e) {
                    System.err.println("Failed to cleanup issue " + issue.key() + ": " + e.getMessage());
                    // Continue with other issues
                }
            }
        } catch (Exception e) {
            System.err.println("Error during issue cleanup: " + e.getMessage());
        }
    }
}

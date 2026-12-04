package net.sigmalab.maven.plugin.jira.testClasses;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import net.sigmalab.maven.plugin.jira.GenerateReleaseNotesMojo;
import net.sigmalab.maven.plugin.jira.client.JiraClient;
import net.sigmalab.maven.plugin.jira.client.JiraIssue;
import net.sigmalab.maven.plugin.jira.client.SearchPage;

public class GenerateReleaseNotesMojoTest {
    private static final String RELEASE_VERSION = "3.3.2.SR1";

    private static final List<JiraIssue> ISSUES = List.of(JiraIssue.of("DUMMY-1", "Dummy Issue"),
            JiraIssue.of("DUMMY-4", "Dummy Issue"), JiraIssue.of("DUMMY-3", "Dummy Issue"),
            JiraIssue.of("DUMMY-2", "Dummy Issue"));

    private GenerateReleaseNotesMojo releaseNoteMojo;

    @BeforeEach
    public void setUp() throws Exception {
        releaseNoteMojo = new GenerateReleaseNotesMojo();
        
        releaseNoteMojo.setJiraUser("user");
        releaseNoteMojo.setJiraPassword("password");
        releaseNoteMojo.setJiraProjectKey("DUMMY");
        releaseNoteMojo.setJiraURL("https://dummy.jira.server/browse/KEY");
        releaseNoteMojo.setBeforeText("This is BEFORE TEXT");
        releaseNoteMojo.setAfterText("This is AFTER TEXT");
        releaseNoteMojo.setJiraProjectKey("KEY");
        releaseNoteMojo.setSettingsKey("jira");
        releaseNoteMojo.setReleaseVersion(RELEASE_VERSION);
        releaseNoteMojo.setJqlTemplate("project = ''{0}'' AND fixVersion = ''{1}''");
        

        JiraClient client = Mockito.mock(JiraClient.class);
        Mockito.when(client.searchServer(anyString(), anyInt(), anyInt()))
                .thenReturn(new SearchPage(ISSUES, ISSUES.size(), null));
        releaseNoteMojo.setJiraClient(client);
    }

    
    private void testGenerate(File staticFile) throws Exception {
        final String fileName = "target/testFile";
        
        File targetFile = new File(fileName);

        releaseNoteMojo.setTargetFile(targetFile);
        releaseNoteMojo.execute();

        assertThat(targetFile.exists(), is(true));
        // Line by line, so line endings do not matter and a mismatch shows the differing lines
        assertThat(Files.readAllLines(targetFile.toPath()), is(Files.readAllLines(staticFile.toPath())));
    }

    
    /**
     * Test that a release note can be generated in PlainText format
     */
    @Test
    public void testPlainText() throws Exception {        
        releaseNoteMojo.setFormat("PlainTextGenerator");
        File expected = new File("src/test/resources/expectedReleaseNotes.txt");

        testGenerate(expected);
    }
    
    /**
     * Test that a release note can be generated in Markdown format
     */
    @Test
    public void testMarkdown() throws Exception {
        releaseNoteMojo.setFormat("MarkDownGenerator");
        File expected = new File("src/test/resources/expectedReleaseNotes.md");

        testGenerate(expected);
    }
    
    /**
     * Test that a release note can be generated in HTML format 
     */
    @Test
    public void testHTML() throws Exception {
        releaseNoteMojo.setFormat("HtmlGenerator");
        File expected = new File("src/test/resources/expectedReleaseNotes.html");

        testGenerate(expected);
    }
}

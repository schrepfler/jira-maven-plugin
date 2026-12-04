package net.sigmalab.maven.plugin.jira;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;

import java.util.Optional;

import org.junit.jupiter.api.Test;

/** #5: a jiraURL taken from the POM's issueManagement that is not Jira gets a warning. */
class IssueManagementCheckTest {

    private static final String URL = "https://example.com/issues";

    @Test
    void otherTrackerWarns() {
        Optional<String> warning = AbstractJiraMojo.issueManagementWarning(URL, "GitHub Issues", URL);

        assertThat(warning.isPresent(), is(true));
        assertThat(warning.get(), containsString("<issueManagement> names GitHub Issues"));
        assertThat(warning.get(), containsString(URL));
    }

    @Test
    void jiraOrUnnamedSystemIsFine() {
        assertThat(AbstractJiraMojo.issueManagementWarning(URL, "JIRA", URL), is(Optional.empty()));
        assertThat(AbstractJiraMojo.issueManagementWarning(URL, "Atlassian Jira Cloud", URL), is(Optional.empty()));
        assertThat(AbstractJiraMojo.issueManagementWarning(URL, null, URL), is(Optional.empty()));
        assertThat(AbstractJiraMojo.issueManagementWarning(URL, " ", URL), is(Optional.empty()));
    }

    @Test
    void explicitJiraUrlIsNotChecked() {
        assertThat(AbstractJiraMojo.issueManagementWarning("https://jira.example.com", "GitHub", URL),
                is(Optional.empty()));
        assertThat(AbstractJiraMojo.issueManagementWarning(URL, "GitHub", null), is(Optional.empty()));
        assertThat(AbstractJiraMojo.issueManagementWarning(null, "GitHub", URL), is(Optional.empty()));
    }
}

package net.sigmalab.maven.plugin.jira.formats;

import net.sigmalab.maven.plugin.jira.JiraUrl;

import java.io.PrintWriter;

import com.atlassian.jira.rest.client.api.IssueRestClient;
import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.domain.Issue;

public abstract class Generator {
    private JiraRestClient restClient;
    protected IssueRestClient issueClient;
    private Iterable<Issue> issues;
    private String jiraUrl;
    private String beforeText;
    private String afterText;
    
    public Generator(JiraRestClient r, Iterable<Issue> i, String u, String b, String a) {
        this.restClient = r;
        this.issues = i;
        this.issueClient = restClient.getIssueClient();
        this.jiraUrl = u;
        this.beforeText = b;
        this.afterText = a;
    }
    
    public abstract String addHeader();
    public abstract String addHorizontalRule();
    public abstract String addTableHeader();
    public abstract String addRow(Issue i);
    public abstract String addTableFooter();
    public abstract String addBeforeText();
    public abstract String addAfterText();
    public abstract String addFooter();
    
    public void output(PrintWriter ps) {
        ps.print(this.addHeader());
        
        // Only print the beforeText if it's been specified (blank counts as not specified).
        if ( hasText(this.getBeforeText()) ) {
            ps.println(this.addBeforeText());
            ps.println(this.addHorizontalRule());
        }
        
        // Deliberately *not* using println() on the table header and footer as
        // this may sometimes be empty.
        ps.print(this.addTableHeader());
        for ( Issue issue : issues ) {
            ps.println(addRow(issue));
        }
        ps.print(this.addTableFooter());
        
        // Only print the afterText if it's been specified (blank counts as not specified).
        if ( hasText(this.getAfterText()) ) {
            ps.println(this.addHorizontalRule());
            ps.println(this.addAfterText());
        }
        
        ps.print(this.addFooter());
    }

    private static boolean hasText(String text) {
        return text != null && !text.trim().isEmpty();
    }

    /** The issue summary, or an empty string when the issue has none. */
    protected static String summaryOf(Issue i) {
        return i.getSummary() != null ? i.getSummary() : "";
    }

    public String getBeforeText() {
        return beforeText;
    }

    public String getAfterText() {
        return afterText;
    }
    
    protected String computeIssueUrl(Issue i) {
        // The Jira URL may be the site root or any project link (/browse/KEY, /projects/KEY, ...).
        return JiraUrl.parse(jiraUrl).issueUrl(i.getKey());
    }
}

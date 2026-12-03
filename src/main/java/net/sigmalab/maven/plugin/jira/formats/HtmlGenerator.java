package net.sigmalab.maven.plugin.jira.formats;

import static java.text.MessageFormat.format;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.domain.Issue;

public class HtmlGenerator extends Generator {
    static final String ISSUETEMPLATE = "<td>[<a href=\"{0}\">{1}</a>]</td><td>{2}</td>";
    static final String HORIZONTAL_RULE = "<hr/>";
    
    public HtmlGenerator(JiraRestClient r, Iterable<Issue> i, String u, String b, String a) {
        super(r, i, u, b, a);
    }

    @Override
    public String addHeader() {
        return "<html><body>";
    }
    
    @Override
    public String addRow(Issue i) {
        return "<tr>" + 
               format(ISSUETEMPLATE, escape(this.computeIssueUrl(i)), escape(i.getKey()), escape(summaryOf(i))) +
               "</tr>";       
    }

    /**
     * Escapes text taken from Jira for use in HTML content and attribute values. beforeText and
     * afterText are not escaped: they come from the build configuration and may contain markup.
     */
    static String escape(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for ( char c : text.toCharArray() ) {
            switch ( c ) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    @Override
    public String addBeforeText() {
        return "<p>" + getBeforeText() + "</p>";
    }

    @Override
    public String addAfterText() {
        return "<p>" + getAfterText() + "</p>";
    }

    @Override
    public String addFooter() {
        return "</body></html>";
    }

    @Override
    public String addHorizontalRule() {
        return HORIZONTAL_RULE;
    }

    @Override
    public String addTableHeader() {
        return "<table><thead>\n" + 
               "<tr><th>Key</th><th>Summary</th></tr>\n" + 
               "</thead>\n" +
               "<tbody>\n";
    }

    @Override
    public String addTableFooter() {
        return "</tbody>\n" +
               "</table>\n";
    }

}

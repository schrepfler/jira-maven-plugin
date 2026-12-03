package net.sigmalab.maven.plugin.jira.formats;


import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.domain.Issue;

public class MarkDownGenerator extends Generator {
    static final String HORIZONTAL_RULE = "---";
    
    public MarkDownGenerator(JiraRestClient r, Iterable<Issue> i, String u, String b, String a) {
        super(r, i, u, b, a);
    }

    @Override
    public String addHeader() {
        return "";
    }

    @Override
    public String addRow(Issue i) {
        StringBuilder row = new StringBuilder("|");
        for ( IssueColumns.Column column : getColumns() ) {
            String cell = column.isKey() ? "[" + i.getKey() + "](" + this.computeIssueUrl(i) + ")" : escapeCell(column.text(i));
            row.append(' ').append(cell).append(" |");
        }
        return row.toString();
    }

    /** Keeps a summary inside its table cell: escapes '|' and folds line breaks into spaces. */
    static String escapeCell(String text) {
        return text.replace("\\", "\\\\").replace("|", "\\|").replaceAll("\\R", " ");
    }

    @Override
    public String addBeforeText() {
        return getBeforeText();
    }

    @Override
    public String addAfterText() {
        return getAfterText();
    }

    @Override
    public String addFooter() {
        return "";
    }

    @Override
    public String addGroupHeading(String group) {
        // A blank line ends the previous table and separates the heading from the next one.
        return "### " + escapeCell(group) + "\n";
    }

    @Override
    public String addHorizontalRule() {
        return HORIZONTAL_RULE;
    }

    @Override
    public String addTableHeader() {
        StringBuilder titles = new StringBuilder("|");
        StringBuilder rule = new StringBuilder("|");
        for ( IssueColumns.Column column : getColumns() ) {
            String title = column.isKey() ? "ISSUE KEY" : escapeCell(column.title(getIssues())).toUpperCase(java.util.Locale.ROOT);
            titles.append(' ').append(title).append(" |");
            rule.append("-".repeat(title.length() + 2)).append('|');
        }
        return titles + "\n" + rule + "\n";
    }

    @Override
    public String addTableFooter() {
        return "";
    }

}

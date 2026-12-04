package net.sigmalab.maven.plugin.jira.formats;


import net.sigmalab.maven.plugin.jira.client.JiraIssue;

public class PlainTextGenerator extends Generator {
    static final String HORIZONTAL_RULE = "==============================";

    
    public PlainTextGenerator(Iterable<JiraIssue> i, String u, String b, String a) {
        super(i, u, b, a);
    }

    @Override
    public String addHeader() {
        return "";
    }

    @Override
    public String addGroupHeading(String group) {
        return group + "\n" + "-".repeat(group.length());
    }

    @Override
    public String addHorizontalRule() {
        return HORIZONTAL_RULE;
    }

    @Override
    public String addRow(JiraIssue i) {
        StringBuilder row = new StringBuilder();
        for ( IssueColumns.Column column : getColumns() ) {
            if ( row.length() > 0 ) {
                row.append('\t');
            }
            row.append(column.isKey() ? "[" + i.key() + "]" : column.text(i).replaceAll("\\R", " "));
        }
        return row.toString();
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
    public String addTableHeader() {
        // Explicitly placing a newline at the end of the string.
        StringBuilder titles = new StringBuilder();
        for ( IssueColumns.Column column : getColumns() ) {
            if ( titles.length() > 0 ) {
                titles.append('\t');
            }
            titles.append(column.isKey() ? "ISSUE KEY" : column.title(getIssues()).toUpperCase(java.util.Locale.ROOT));
        }
        return titles + System.getProperty("line.separator");
    }

    @Override
    public String addTableFooter() {
        return "";
    }

}

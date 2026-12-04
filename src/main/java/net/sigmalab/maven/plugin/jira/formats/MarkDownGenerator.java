package net.sigmalab.maven.plugin.jira.formats;


import java.util.List;
import java.util.stream.Collectors;

import net.sigmalab.maven.plugin.jira.commits.ConventionalCommit;
import net.sigmalab.maven.plugin.jira.client.JiraIssue;

public class MarkDownGenerator extends Generator {
    /**
     * With a blank line on each side: directly under a line of text, {@code ---} would turn that line (the
     * beforeText) into a heading, and a table needs a blank line before the text that follows it.
     */
    static final String HORIZONTAL_RULE = "\n---\n";
    
    public MarkDownGenerator(Iterable<JiraIssue> i, String u, String b, String a) {
        super(i, u, b, a);
    }

    @Override
    public String addHeader() {
        return "";
    }

    @Override
    public String addRow(JiraIssue i) {
        StringBuilder row = new StringBuilder("|");
        for ( IssueColumns.Column column : getColumns() ) {
            String cell = column.isKey() ? "[" + i.key() + "](" + this.computeIssueUrl(i) + ")" : escapeCell(column.text(i));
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
    public String addCommitSection(String title, List<ConventionalCommit> commits) {
        StringBuilder text = new StringBuilder("\n## ").append(escapeInline(title)).append("\n\n");
        for ( ConventionalCommit commit : commits ) {
            text.append("- ").append(markdown(commit)).append('\n');
        }
        return text.toString();
    }

    @Override
    public String addCommitGaps(List<String> issuesWithoutCommit, List<ConventionalCommit> commitsWithoutIssue) {
        StringBuilder text = new StringBuilder("\n## Gaps\n\n");
        if ( !issuesWithoutCommit.isEmpty() ) {
            text.append("- Issues without a commit: ")
                .append(issuesWithoutCommit.stream().map(this::keyLink).collect(Collectors.joining(", "))).append('\n');
        }
        if ( !commitsWithoutIssue.isEmpty() ) {
            text.append("- Commits without an issue:\n");
            for ( ConventionalCommit commit : commitsWithoutIssue ) {
                text.append("  - ").append(markdown(commit)).append('\n');
            }
        }
        return text.toString();
    }

    private String markdown(ConventionalCommit commit) {
        return commitText(commit, MarkDownGenerator::escapeInline, this::keyLink, c -> {
            String hash = "`" + c.shortHash() + "`";
            return getCommitReport().commitUrl(c).map(url -> "[" + hash + "](" + url + ")").orElse(hash);
        });
    }

    private String keyLink(String key) {
        return "[" + escapeInline(key) + "](" + issueUrl(key) + ")";
    }

    /** Escapes Markdown inline syntax in text taken from commits. */
    static String escapeInline(String text) {
        return text.replaceAll("([\\\\`*_\\[\\]<>#|])", "\\\\$1").replaceAll("\\R", " ");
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

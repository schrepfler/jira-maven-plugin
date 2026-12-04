package net.sigmalab.maven.plugin.jira.formats;

import net.sigmalab.maven.plugin.jira.JiraUrl;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import net.sigmalab.maven.plugin.jira.client.JiraIssue;

import net.sigmalab.maven.plugin.jira.commits.CommitReport;
import net.sigmalab.maven.plugin.jira.commits.ConventionalCommit;
import net.sigmalab.maven.plugin.jira.formats.IssueColumns.Column;

/**
 * Writes release notes in one format. A custom format is a subclass with a public constructor taking
 * {@code (Iterable<JiraIssue> issues, String jiraUrl, String beforeText, String afterText)}, named by its full class
 * name in the {@code format} parameter.
 */
public abstract class Generator {
    private Iterable<JiraIssue> issues;
    private String jiraUrl;
    private String beforeText;
    private String afterText;
    private List<Column> columns = IssueColumns.parse(null);
    private Column groupBy;
    private CommitReport commitReport;
    
    /**
     * @param i the release's issues
     * @param u the Jira URL, used to link issues
     * @param b text before the issues; may be blank
     * @param a text after the issues; may be blank
     */
    public Generator(Iterable<JiraIssue> i, String u, String b, String a) {
        this.issues = i;
        this.jiraUrl = u;
        this.beforeText = b;
        this.afterText = a;
    }
    
    public abstract String addHeader();
    public abstract String addHorizontalRule();
    public abstract String addTableHeader();
    public abstract String addRow(JiraIssue i);
    public abstract String addTableFooter();
    public abstract String addBeforeText();
    public abstract String addAfterText();
    public abstract String addFooter();
    
    /**
     * Writes the release notes, with the platform's line separator throughout (the pieces a format returns may use
     * {@code \n}).
     */
    public void output(PrintWriter ps) {
        StringWriter buffer = new StringWriter();
        try ( PrintWriter out = new PrintWriter(buffer) ) {
            write(out);
        }
        ps.print(withLineSeparator(buffer.toString(), System.lineSeparator()));
        ps.flush();
    }

    /** Replaces every line break ({@code \r\n} or {@code \n}) with the separator. */
    static String withLineSeparator(String text, String separator) {
        return text.replaceAll("\\r\\n|\\n", Matcher.quoteReplacement(separator));
    }

    private void write(PrintWriter ps) {
        ps.print(this.addHeader());
        
        // Only print the beforeText if it's been specified (blank counts as not specified).
        if ( hasText(this.getBeforeText()) ) {
            ps.println(this.addBeforeText());
            ps.println(this.addHorizontalRule());
        }
        
        if ( groupBy == null ) {
            printTable(ps, issues);
        } else {
            boolean first = true;
            for ( Map.Entry<String, List<JiraIssue>> group : groups().entrySet() ) {
                if ( !first ) {
                    ps.println();
                }
                first = false;
                ps.println(addGroupHeading(group.getKey()));
                printTable(ps, group.getValue());
            }
        }
        
        if ( commitReport != null ) {
            for ( CommitReport.Section section : commitReport.sections() ) {
                ps.print(addCommitSection(section.title(), section.commits()));
            }
            if ( commitReport.hasGaps() ) {
                ps.print(addCommitGaps(commitReport.issuesWithoutCommit(), commitReport.commitsWithoutIssue()));
            }
        }

        // Only print the afterText if it's been specified (blank counts as not specified).
        if ( hasText(this.getAfterText()) ) {
            ps.println(this.addHorizontalRule());
            ps.println(this.addAfterText());
        }
        
        ps.print(this.addFooter());
    }

    private void printTable(PrintWriter ps, Iterable<JiraIssue> rows) {
        // Deliberately *not* using println() on the table header and footer as
        // this may sometimes be empty.
        ps.print(this.addTableHeader());
        if ( rows != null ) {
            for ( JiraIssue issue : rows ) {
                ps.println(addRow(issue));
            }
        }
        ps.print(this.addTableFooter());
    }

    /** Issues grouped by the {@link #setGroupBy(String) groupBy} column, in order of first appearance. */
    private Map<String, List<JiraIssue>> groups() {
        Map<String, List<JiraIssue>> groups = new LinkedHashMap<>();
        if ( issues != null ) {
            for ( JiraIssue issue : issues ) {
                String value = groupBy.text(issue);
                groups.computeIfAbsent(value.isEmpty() ? NO_GROUP : value, k -> new ArrayList<>()).add(issue);
            }
        }
        return groups;
    }

    /** The group name used for issues whose groupBy field is empty. */
    public static final String NO_GROUP = "(none)";

    /**
     * The heading printed before each group's table when issues are grouped. Formats may override it;
     * the default is the group name.
     */
    public String addGroupHeading(String group) {
        return group;
    }

    /**
     * Sets the columns the built-in formats show, by name (see {@link IssueColumns}).
     * @throws IllegalArgumentException for an unknown column
     */
    public void setColumns(List<String> names) {
        this.columns = IssueColumns.parse(names);
    }

    /**
     * Groups issues by a column's value, such as {@code type}; null or blank for no grouping.
     * @throws IllegalArgumentException for an unknown column
     */
    public void setGroupBy(String name) {
        if ( name == null || name.trim().isEmpty() || "none".equalsIgnoreCase(name.trim()) ) {
            this.groupBy = null;
            return;
        }
        this.groupBy = IssueColumns.parse(java.util.Collections.singletonList(name)).get(0);
    }

    /** The release's conventional commits, printed after the issues; null when not requested. */
    public void setCommitReport(CommitReport commitReport) {
        this.commitReport = commitReport;
    }

    protected CommitReport getCommitReport() {
        return commitReport;
    }

    /**
     * One section of conventional commits, such as Features. Formats may override it; the default is plain text.
     * Printed as is: include line breaks.
     */
    public String addCommitSection(String title, List<ConventionalCommit> commits) {
        StringBuilder text = new StringBuilder("\n").append(title).append('\n').append("-".repeat(title.length()))
                .append('\n');
        for ( ConventionalCommit commit : commits ) {
            text.append("- ").append(commitText(commit, Function.identity(), Function.identity(), ConventionalCommit::shortHash))
                    .append('\n');
        }
        return text.toString();
    }

    /**
     * The gaps between Jira and git: issues no commit mentions, and shown commits that mention no issue. Formats may
     * override it; the default is plain text. Printed as is: include line breaks.
     */
    public String addCommitGaps(List<String> issuesWithoutCommit, List<ConventionalCommit> commitsWithoutIssue) {
        StringBuilder text = new StringBuilder("\nGaps\n----\n");
        if ( !issuesWithoutCommit.isEmpty() ) {
            text.append("Issues without a commit: ").append(String.join(", ", issuesWithoutCommit)).append('\n');
        }
        if ( !commitsWithoutIssue.isEmpty() ) {
            text.append("Commits without an issue:\n");
            for ( ConventionalCommit commit : commitsWithoutIssue ) {
                text.append("- ").append(commitText(commit, Function.identity(), Function.identity(), ConventionalCommit::shortHash))
                        .append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Renders {@code type(scope)!: description (KEY-n) hash}: issue keys in the header are rendered in place with
     * {@code key}, keys found only in the body are listed after it, and plain text goes through {@code escape}.
     *
     * @param escape escapes plain text for the format
     * @param key renders an issue key, such as a link
     * @param hash renders the commit's short hash, given the commit
     */
    protected String commitText(ConventionalCommit commit, Function<String, String> escape, Function<String, String> key,
            Function<ConventionalCommit, String> hash) {
        StringBuilder text = new StringBuilder();
        String header = commit.header();
        List<String> keys = commit.issueKeys();
        int at = 0;
        if ( !keys.isEmpty() ) {
            Pattern anyKey = Pattern.compile("\\b(" + keys.stream().map(Pattern::quote).collect(Collectors.joining("|"))
                    + ")\\b");
            Matcher m = anyKey.matcher(header);
            while ( m.find() ) {
                text.append(escape.apply(header.substring(at, m.start()))).append(key.apply(m.group()));
                at = m.end();
            }
        }
        text.append(escape.apply(header.substring(at)));
        List<String> bodyOnly = keys.stream().filter(k -> !Pattern.compile("\\b" + Pattern.quote(k) + "\\b")
                .matcher(header).find()).collect(Collectors.toList());
        if ( !bodyOnly.isEmpty() ) {
            text.append(" (").append(bodyOnly.stream().map(key).collect(Collectors.joining(", "))).append(')');
        }
        return text.append(' ').append(hash.apply(commit)).toString();
    }

    /** The browser link to an issue, by key. */
    protected String issueUrl(String issueKey) {
        return JiraUrl.parse(jiraUrl).issueUrl(issueKey);
    }

    /** The configured columns, in order. */
    protected List<Column> getColumns() {
        return columns;
    }

    /** All issues in the release notes. */
    protected Iterable<JiraIssue> getIssues() {
        return issues;
    }

    private static boolean hasText(String text) {
        return text != null && !text.trim().isEmpty();
    }

    /** The issue summary, or an empty string when the issue has none. */
    protected static String summaryOf(JiraIssue i) {
        return i.summary() != null ? i.summary() : "";
    }

    public String getBeforeText() {
        return beforeText;
    }

    public String getAfterText() {
        return afterText;
    }
    
    protected String computeIssueUrl(JiraIssue i) {
        // The Jira URL may be the site root or any project link (/browse/KEY, /projects/KEY, ...).
        return JiraUrl.parse(jiraUrl).issueUrl(i.key());
    }
}

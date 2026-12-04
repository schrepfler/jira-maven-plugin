package net.sigmalab.maven.plugin.jira.formats;


import java.util.List;
import java.util.stream.Collectors;

import net.sigmalab.maven.plugin.jira.commits.ConventionalCommit;
import net.sigmalab.maven.plugin.jira.client.JiraIssue;

public class HtmlGenerator extends Generator {
    static final String HORIZONTAL_RULE = "<hr/>";
    
    public HtmlGenerator(Iterable<JiraIssue> i, String u, String b, String a) {
        super(i, u, b, a);
    }

    @Override
    public String addHeader() {
        // The file is written as UTF-8; without the declaration a browser opening it from disk may guess otherwise.
        return "<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\"></head><body>";
    }
    
    @Override
    public String addRow(JiraIssue i) {
        StringBuilder row = new StringBuilder("<tr>");
        for ( IssueColumns.Column column : getColumns() ) {
            if ( column.isKey() ) {
                row.append("<td>[<a href=\"").append(escape(this.computeIssueUrl(i))).append("\">")
                   .append(escape(i.key())).append("</a>]</td>");
            } else {
                row.append("<td>").append(escape(column.text(i))).append("</td>");
            }
        }
        return row.append("</tr>").toString();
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
    public String addGroupHeading(String group) {
        return "<h3>" + escape(group) + "</h3>";
    }

    @Override
    public String addCommitSection(String title, List<ConventionalCommit> commits) {
        StringBuilder html = new StringBuilder("<h2>").append(escape(title)).append("</h2>\n<ul>\n");
        for ( ConventionalCommit commit : commits ) {
            html.append("<li>").append(html(commit)).append("</li>\n");
        }
        return html.append("</ul>\n").toString();
    }

    @Override
    public String addCommitGaps(List<String> issuesWithoutCommit, List<ConventionalCommit> commitsWithoutIssue) {
        StringBuilder html = new StringBuilder("<h2>Gaps</h2>\n<ul>\n");
        if ( !issuesWithoutCommit.isEmpty() ) {
            html.append("<li>Issues without a commit: ")
                .append(issuesWithoutCommit.stream().map(this::keyLink).collect(Collectors.joining(", ")))
                .append("</li>\n");
        }
        if ( !commitsWithoutIssue.isEmpty() ) {
            html.append("<li>Commits without an issue:\n<ul>\n");
            for ( ConventionalCommit commit : commitsWithoutIssue ) {
                html.append("<li>").append(html(commit)).append("</li>\n");
            }
            html.append("</ul></li>\n");
        }
        return html.append("</ul>\n").toString();
    }

    private String html(ConventionalCommit commit) {
        return commitText(commit, HtmlGenerator::escape, this::keyLink, c -> {
            String hash = "<code>" + escape(c.shortHash()) + "</code>";
            return getCommitReport().commitUrl(c).map(url -> "<a href=\"" + escape(url) + "\">" + hash + "</a>")
                    .orElse(hash);
        });
    }

    private String keyLink(String key) {
        return "<a href=\"" + escape(issueUrl(key)) + "\">" + escape(key) + "</a>";
    }

    @Override
    public String addHorizontalRule() {
        return HORIZONTAL_RULE;
    }

    @Override
    public String addTableHeader() {
        StringBuilder titles = new StringBuilder("<tr>");
        for ( IssueColumns.Column column : getColumns() ) {
            titles.append("<th>").append(escape(column.title(getIssues()))).append("</th>");
        }
        return "<table><thead>\n" + 
               titles.append("</tr>\n") + 
               "</thead>\n" +
               "<tbody>\n";
    }

    @Override
    public String addTableFooter() {
        return "</tbody>\n" +
               "</table>\n";
    }

}

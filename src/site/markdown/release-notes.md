# Release notes

`generate-release-notes` searches Jira with `jqlTemplate` (default: `project = '{0}' AND fixVersion = '{1}'`, where
`{0}` is the project key and `{1}` the release version without `-SNAPSHOT`) and writes the issues it finds.

```xml
<configuration>
  <format>MarkDownGenerator</format>
  <jqlTemplate>project = ''{0}'' AND fixVersion = ''{1}'' AND status in (Resolved, Closed, Done)</jqlTemplate>
  <beforeText>Changes in this release:</beforeText>
</configuration>
```

Single quotes in `jqlTemplate` are doubled, as it is a `java.text.MessageFormat` pattern.

## Formats

| `format` | Default file |
|----------|--------------|
| `PlainTextGenerator` (default) | `target/releaseNotes.txt` |
| `MarkDownGenerator` | `target/releaseNotes.md` |
| `HtmlGenerator` | `target/releaseNotes.html` |

`targetFile` chooses another file; its directory is created if needed. Text from Jira is escaped for Markdown and HTML;
`beforeText` and `afterText` are not, so they may contain markup.

## Columns

`columns` (`-Djira.releaseNotes.columns=key,type,summary`) chooses the fields shown for each issue, in order.
The default is `key, summary`.

| Column | Shows |
|--------|-------|
| `key` | Issue key, linked to the issue in Markdown and HTML |
| `summary`, `type`, `status`, `priority`, `resolution` | The field's name |
| `assignee`, `reporter` | Display name |
| `components`, `labels`, `fixVersions` | Comma-separated names |
| `created`, `updated`, `due` | Date, `yyyy-MM-dd` |
| `customfield_10010` | Any custom field by id: option values and user names, comma-separated for lists. Its heading is the field's name in Jira. |

## Grouping

`groupBy` (`-Djira.releaseNotes.groupBy=type`) splits the notes into one section per value of a column: with `type`,
a section each for Bug, Story, Task and so on. Sections appear in the order their first issue was found; issues
with an empty value go under `(none)`.

```xml
<configuration>
  <format>MarkDownGenerator</format>
  <columns>
    <column>key</column>
    <column>summary</column>
    <column>assignee</column>
  </columns>
  <groupBy>type</groupBy>
</configuration>
```

## Number of issues

The search reads every page of results up to `maxIssues` (default 500) and warns when more issues matched.

## Your own format

`format` also accepts the fully qualified name of your own class extending
`net.sigmalab.maven.plugin.jira.formats.Generator`, added as a dependency of the plugin. It needs this constructor:

```java
public MyFormat(JiraRestClient client, Iterable<Issue> issues, String jiraUrl, String beforeText, String afterText) {
    super(client, issues, jiraUrl, beforeText, afterText);
}
```

and implements the pieces that `Generator.output(PrintWriter)` assembles:

```java
public abstract String addHeader();
public abstract String addHorizontalRule();
public abstract String addTableHeader();
public abstract String addRow(Issue issue);
public abstract String addTableFooter();
public abstract String addBeforeText();
public abstract String addAfterText();
public abstract String addFooter();
```

`addGroupHeading(String group)` may be overridden for grouped notes, and `output` to change the overall structure.
`getColumns()` gives the configured columns (`column.title(issues)`, `column.text(issue)`), `computeIssueUrl(issue)` the
link to an issue, and the `issueClient` field the Jira issue client for further lookups.

```xml
<plugin>
  <groupId>net.sigmalab.maven.plugins</groupId>
  <artifactId>jira-maven-plugin</artifactId>
  <configuration>
    <format>com.example.MyFormat</format>
  </configuration>
  <dependencies>
    <dependency>
      <groupId>com.example</groupId>
      <artifactId>my-release-note-format</artifactId>
      <version>1.0</version>
    </dependency>
  </dependencies>
</plugin>
```

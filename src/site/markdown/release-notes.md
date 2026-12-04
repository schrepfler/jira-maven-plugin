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

## Commits

With `commits` (`-Djira.releaseNotes.commits=true`) the release notes also list the release's
[conventional commits](https://www.conventionalcommits.org/en/v1.0.0/), read with the `git` command line, after the
issues:

```markdown
## Breaking changes
- feat(api)!: replace /search [KEY-12](https://jira.example.com/browse/KEY-12) [`a1b2c3d`](https://github.com/o/r/commit/a1b2c3d…)
## Features
- feat(ui): dark mode `9f8e7d6`
## Fixes
- fix: totals ([KEY-3](https://jira.example.com/browse/KEY-3)) `1234abc`
## Gaps
- Issues without a commit: [KEY-9](https://jira.example.com/browse/KEY-9)
- Commits without an issue:
  - feat(ui): dark mode `9f8e7d6`
```

- **Which commits:** from the previous release tag up to HEAD, merges excluded, newest first. The previous tag is the
  latest tag matching `commitTagPattern` (default `v*`) that HEAD descends from; tags on HEAD itself are skipped, so
  building from the release tag works. `commitsSince` (a tag, branch or commit) sets the start explicitly. With no
  earlier tag, all history is used.
- **Sections:** commits marked breaking (`!` or a `BREAKING CHANGE:` footer) come first, whatever their type. Then
  one section per `commitSections` entry, in order, default `feat=Features, fix=Fixes, perf=Performance`. Other
  types (chore, docs, refactor...) and messages that are not conventional are left out.
- **Issues:** keys of the project (`KEY-123`) anywhere in a commit message link the commit to the issue.
- **Gaps:** issues of the release that no commit mentions, and shown commits that mention no issue.
- **Links:** issue keys link to Jira; commit hashes link to the commit when the POM's `<scm><url>` is on GitHub or
  GitLab.

```xml
<configuration>
  <format>MarkDownGenerator</format>
  <commits>true</commits>
  <commitSections>
    <commitSection>feat=New features</commitSection>
    <commitSection>fix=Bug fixes</commitSection>
    <commitSection>docs=Documentation</commitSection>
  </commitSections>
</configuration>
```

Problems with git (not installed, not a repository, an unknown `commitsSince`) do not fail the build: the release
notes are written without commits, with a warning. In a shallow clone the previous tag may be missing: fetch the
full history in CI, for example with `actions/checkout` and `fetch-depth: 0`.

## In Jira's Releases page

Jira shows a version's description on its Releases page. Since 0.15.0 the goal also writes the release notes there,
replacing the description. To turn it off:

```xml
<configuration>
  <updateVersionDescription>false</updateVersionDescription>
</configuration>
```

or `-Djira.releaseNotes.updateVersionDescription=false` on the command line.

- The description gets exactly the text of the file. Jira shows it as plain text, so the plain-text (default) or
  Markdown format reads best; HTML shows its tags.
- The previous description is shown in the build log, so text written by hand can be recovered.
- Jira Cloud allows 16,384 bytes in a description. Longer notes are cut after the last line that fits, with a line
  saying so, and the build warns. The file always has the full notes.
- Running the build again sends nothing when the description already holds the same notes.
- Editing a version needs Jira's *Administer Projects* permission; reading the issues does not. When the description
  cannot be written (no permission, no such version, or Jira refuses it), the build only warns.

## Number of issues

The search reads every page of results up to `maxIssues` (default 500) and warns when more issues matched.

## Your own format

`format` also accepts the fully qualified name of your own class extending
`net.sigmalab.maven.plugin.jira.formats.Generator`, added as a dependency of the plugin. It needs this constructor:

```java
public MyFormat(Iterable<JiraIssue> issues, String jiraUrl, String beforeText, String afterText) {
    super(issues, jiraUrl, beforeText, afterText);
}
```

`JiraIssue` (in `net.sigmalab.maven.plugin.jira.client`) holds what the plugin reads from Jira: `key()`, `summary()`,
`type()`, `status()`, `priority()`, `resolution()`, `assignee()`, `reporter()`, `components()`, `labels()`,
`fixVersions()`, `created()`, `updated()`, `due()`, and `field(id)` for custom fields.

**Upgrading a format from 0.13 or earlier:** until 0.13, formats got the Atlassian Jira client and its `Issue` class.
Since 0.14 they don't: drop the first constructor argument, replace `Issue` with `JiraIssue` and its getters with the
accessors above (`getKey()` becomes `key()`, `getSummary()` becomes `summary()`, and so on). A format that still has the
old constructor fails the build with a message pointing here.

and implements the pieces that `Generator.output(PrintWriter)` assembles:

```java
public abstract String addHeader();
public abstract String addHorizontalRule();
public abstract String addTableHeader();
public abstract String addRow(JiraIssue issue);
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

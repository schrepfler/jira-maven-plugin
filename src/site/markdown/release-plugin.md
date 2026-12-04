# With the Maven Release Plugin

Combined with `mvn release:prepare release:perform`, the plugin can release the Jira version being built, write its
release notes, and create the next development version:

- `release:perform` runs `deploy` on the release, which releases the Jira version and writes the notes;
- `create-new-jira-version` runs at `install`, so the next development version (without `-SNAPSHOT`) is created in
  Jira when `release:prepare` builds it. A version that already exists is left alone.

A version that is already released in Jira is left alone too (since 0.14.1): running the build again does not change
its release date or touch its issues.

To fill in more of Jira's Releases page (since 0.15.0), set `versionStartDate` to `today` on `create-new-jira-version`,
so each new version starts on the day the previous one was released, and `updateVersionDescription` on
`generate-release-notes`, so the release's description holds its notes (see
[Release notes](release-notes.html#in-jiras-releases-page)).

```xml
<plugin>
  <groupId>net.sigmalab.maven.plugins</groupId>
  <artifactId>jira-maven-plugin</artifactId>
  <inherited>false</inherited>
  <configuration>
    <settingsKey>jira</settingsKey>
  </configuration>
  <executions>
    <!-- 1. Release the version being deployed -->
    <execution>
      <id>release-jira-version</id>
      <phase>deploy</phase>
      <goals>
        <goal>release-jira-version</goal>
      </goals>
    </execution>

    <!-- 2. Write its release notes -->
    <execution>
      <id>generate-release-notes</id>
      <phase>deploy</phase>
      <goals>
        <goal>generate-release-notes</goal>
      </goals>
      <configuration>
        <format>PlainTextGenerator</format>
        <groupBy>type</groupBy>
        <updateVersionDescription>true</updateVersionDescription>
        <jqlTemplate>project = ''{0}'' AND status in (Resolved, Closed, Done) AND fixVersion = ''{1}''</jqlTemplate>
      </configuration>
    </execution>

    <!-- 3. Create the next development version -->
    <execution>
      <id>create-new-jira-version</id>
      <phase>install</phase>
      <goals>
        <goal>create-new-jira-version</goal>
      </goals>
      <configuration>
        <versionStartDate>today</versionStartDate>
      </configuration>
    </execution>
  </executions>
</plugin>
```

## Unresolved issues

A version can still have unresolved issues when it is released. Jira's release dialog asks what to do with them;
`unresolvedIssues` (`-Djira.release.unresolvedIssues`) answers for `release-jira-version`:

| Value | What happens |
|-------|--------------|
| `warn` (default) | The issues are listed in a warning, and the version is released |
| `fail` | The build fails and the version stays unreleased |
| `move` | The issues move to `moveUnresolvedTo` (`-Djira.release.moveUnresolvedTo`), by default the next unreleased version in the project's version order, then the version is released. Their other fix versions are kept |
| `ignore` | The plugin does not look for unresolved issues |

Unresolved means without a resolution (`resolution IS EMPTY`). With `fail` or `move`, nothing changes in Jira when the
search fails, when there is no version to move to, or when more than 1000 issues are unresolved.

```xml
<configuration>
  <unresolvedIssues>move</unresolvedIssues>
</configuration>
```

## Versions named after the artifact

Jira versions belong to a project, not to a component. When several artifacts share one Jira project, name the
versions after the artifact: `finalNameUsedForVersion` makes `create-new-jira-version` use
`${project.build.finalName}` (by default `${project.artifactId}-${project.version}`), and the other two goals are given
the same name:

```xml
<configuration>
  <finalNameUsedForVersion>true</finalNameUsedForVersion>          <!-- create-new-jira-version -->
  <releaseVersion>${project.artifactId}-${project.version}</releaseVersion> <!-- release / release notes -->
</configuration>
```

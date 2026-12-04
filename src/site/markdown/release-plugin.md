# With the Maven Release Plugin

Combined with `mvn release:prepare release:perform`, the plugin can release the Jira version being built, write its
release notes, and create the next development version:

- `release:perform` runs `deploy` on the release, which releases the Jira version and writes the notes;
- `create-new-jira-version` runs at `install`, so the next development version (without `-SNAPSHOT`) is created in
  Jira when `release:prepare` builds it. A version that already exists is left alone.

A version that is already released in Jira is left alone too (since 0.14.1): running the build again does not change
its release date or touch its issues.

Since 0.15.0 the plugin also fills in Jira's Releases page: `create-new-jira-version` gives the new version today as
its start date, so each version starts on the day the previous one was released, and `generate-release-notes`
writes the notes into the released version's description (see
[Release notes](release-notes.html#in-jiras-releases-page)). Turn them off with `<versionStartDate>none</versionStartDate>`
and `<updateVersionDescription>false</updateVersionDescription>`.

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
    </execution>
  </executions>
</plugin>
```

## What "released" means

Releasing a version in Jira means different things to different teams:

- **The build is the release.** The version is released when the artifact is tagged and deployed. Bind
  `release-jira-version` to `deploy`, as above.
- **The deployment is the release.** The version is released when it reaches production, maybe after QA, staging
  and sign-off. Leave `release-jira-version` out of the Maven build, and run it from the deployment pipeline instead:
  `mvn jira:release-jira-version -DreleaseVersion=1.2.0`. Creating the next version and writing the release notes can
  still happen in the build.

### Approvals (Jira Cloud)

Jira Cloud releases can require approvals before they move to Released. Since 0.15.0, `release-jira-version` asks Jira
Cloud first, and when Jira holds the release back it does not release over the approvers' heads.
`pendingApprovals` (`-Djira.release.pendingApprovals`) says what happens then:

| Value | What happens |
|-------|--------------|
| `wait` (default) | The version stays unreleased, with a warning naming Jira's reason; the build goes on. Release it in Jira once it is approved |
| `fail` | The build fails and the version stays unreleased |
| `ignore` | Jira is not asked, and the version is released as before |

`wait` is the default because the goal usually runs at `deploy`, after the artifacts are deployed: failing there
would leave a Maven release half done over something only the approvers can change.

The check reads Jira Cloud's GraphQL API on the same site (`/gateway/api/graphql`) with the same credentials; it
changes nothing. When the version has custom release stages, the build log shows the stage it is in. On Jira Server
and Data Center, which have no approvals, nothing is asked when `jiraDeployment` is `server`; with `auto` on another
host, the check finds no Jira Cloud and is skipped quietly. If Jira Cloud cannot be asked, the build warns and
releases as before.

Jira Cloud's Releases page offers more than the plugin uses so far (custom stages, approvers, a release driver, a
rich-text section). Ideas for using them are collected in
[issue #428](https://github.com/schrepfler/jira-maven-plugin/issues/428).

## Unresolved issues

A version can still have unresolved issues when it is released. Jira's release dialog asks what to do with them;
`unresolvedIssues` (`-Djira.release.unresolvedIssues`) answers for `release-jira-version`:

| Value | What happens |
|-------|--------------|
| `warn` (default) | The issues are listed in a warning, and the version is released |
| `fail` | The build fails and the version stays unreleased |
| `move` | The issues move to `moveUnresolvedTo` (`-Djira.release.moveUnresolvedTo`), by default the next unreleased version in the project's version order, then the version is released. Their other fix versions are kept |
| `remove` | The version is taken off the issues' fix versions, which leaves them for later planning; their other fix versions are kept (since 0.15.0) |
| `ignore` | The plugin does not look for unresolved issues |

Unresolved means without a resolution (`resolution IS EMPTY`). With `fail`, `move` or `remove`, nothing changes in Jira
when the search fails, when there is no version to move to, or when more than 1000 issues are unresolved.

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

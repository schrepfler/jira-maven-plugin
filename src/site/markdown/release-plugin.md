# With the Maven Release Plugin

Combined with `mvn release:prepare release:perform`, the plugin can release the Jira version being built, write its
release notes, and create the next development version:

- `release:perform` runs `deploy` on the release, which releases the Jira version and writes the notes;
- `create-new-jira-version` runs at `install`, so the next development version (without `-SNAPSHOT`) is created in
  Jira when `release:prepare` builds it. A version that already exists is left alone.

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
        <format>HtmlGenerator</format>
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

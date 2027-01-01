# Jira Maven Plugin

[![Java CI with Maven](https://github.com/schrepfler/jira-maven-plugin/actions/workflows/maven.yml/badge.svg?branch=develop)](https://github.com/schrepfler/jira-maven-plugin/actions/workflows/maven.yml)
[![Maven Central](https://img.shields.io/maven-central/v/net.sigmalab.maven.plugins/jira-maven-plugin)](https://central.sonatype.com/artifact/net.sigmalab.maven.plugins/jira-maven-plugin)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

Keeps the fix versions of a Jira project in step with your Maven builds, and writes release notes from Jira.
Works with Jira Cloud, Jira Server (7.0 and later) and Jira Data Center.

| Goal | What it does |
|------|--------------|
| `jira:create-new-jira-version` | Creates the development version (without `-SNAPSHOT`) in the Jira project, starting today, unless it already exists |
| `jira:release-jira-version` | Marks the version as released, with today's date; optionally handles its unresolved issues |
| `jira:generate-release-notes` | Writes the issues fixed in a version as plain text, Markdown or HTML, optionally with the release's conventional commits, and puts the notes in the version's description in Jira |

**Documentation: <https://schrepfler.github.io/jira-maven-plugin/>**: usage, authentication, release notes, use with
the Maven Release Plugin, and a reference page for every goal and parameter.

## Quick start

Requires Java 17+ and Maven 3.9.0+ (Maven 4 is tested too).

```xml
<plugin>
  <groupId>net.sigmalab.maven.plugins</groupId>
  <artifactId>jira-maven-plugin</artifactId>
  <version>0.14.1</version>
  <configuration>
    <jiraURL>https://example.atlassian.net/browse/KEY</jiraURL>
    <settingsKey>jira</settingsKey>  <!-- credentials: a <server> with this id in settings.xml -->
  </configuration>
</plugin>
```

```xml
<!-- ~/.m2/settings.xml -->
<server>
  <id>jira</id>
  <username>you@example.com</username>                 <!-- Jira Cloud: account e-mail -->
  <configuration>
    <jiraPersonalAccessToken>{encrypted-token}</jiraPersonalAccessToken>  <!-- Cloud API token -->
  </configuration>
</server>
```

```shell
mvn jira:generate-release-notes -Djira.releaseNotes.groupBy=type
```

`jiraURL` defaults to your POM's `<issueManagement><url>`, and the project key is taken from the URL. For Data Center,
use a personal access token without a username, or a username and `<password>`; see
[Authentication](https://schrepfler.github.io/jira-maven-plugin/authentication.html).

## Versions

| Plugin | Java (Maven JVM) | Maven | Jira REST client | Notes |
|--------|------------------|-------|------------------|-------|
| 0.15.x | 17+ | 3.9.0+ | built in | Current line |
| 0.14.x | 17+ | 3.9.5+ | built in | Superseded by 0.15.x; custom release-note formats need a new constructor |
| 0.13.x | 25+ | 3.9.5+ | Atlassian 8.x | Superseded by 0.14.x |
| 0.12.x | 25+ | 3.9.5+ | Atlassian 8.x | Superseded by 0.14.x |
| 0.11.x | 25+ | 3.9.5+ | Atlassian 8.x | Superseded by 0.14.x |
| 0.10.x | 21+ | 3.9.5+ | Atlassian 7.x | Maintained. Use 0.10.2 or later: **0.10.0 does not work** (goals fail to load) |
| 0.9.7  | 8+  | 3.x | Atlassian 5.2.x | Last 0.9 release on Maven Central |

Up to 0.13.x the Java requirement came from the Atlassian Jira REST client, which runs inside the Maven JVM. Since
0.14.0 the plugin talks to Jira's REST API with the JDK's own HTTP client, so it needs only Java 17. Changes in each
release are in the [GitHub releases](https://github.com/schrepfler/jira-maven-plugin/releases).

## Building

```shell
./mvnw verify          # unit, WireMock and invoker tests (Java 17+)
./mvnw verify site     # documentation site with test and coverage reports, in target/site
```

Tests against a real Jira are opt-in (`-Pintegration-tests`); see
[src/test/.../integration/README.md](src/test/java/net/sigmalab/maven/plugin/jira/integration/README.md).
Parameter validation rules are listed in [PARAMETER_VALIDATION.md](PARAMETER_VALIDATION.md). Contributors and coding
agents: [AGENTS.md](AGENTS.md) covers the architecture, branches and release process.

## License

[Apache License 2.0](LICENSE)

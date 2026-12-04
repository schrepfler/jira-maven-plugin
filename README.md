![Java CI with Maven](https://github.com/schrepfler/jira-maven-plugin/workflows/Java%20CI%20with%20Maven/badge.svg) ![Maven Package](https://github.com/schrepfler/jira-maven-plugin/workflows/Maven%20Package/badge.svg)

[![Join the chat at https://gitter.im/jira-maven-plugin/Lobby](https://img.shields.io/badge/gitter-join%20chat-blue.svg)](https://gitter.im/jira-maven-plugin/Lobby)

Jira Maven Plugin
=

This Maven plugin allows the manipulation of Atlassian Jira project fixVersions within the project associated with the built component.

## Versions

| Plugin | Java (Maven JVM) | Maven | Jira REST client | Notes |
|--------|------------------|-------|------------------|-------|
| 0.14.x | 17+ | 3.9.5+ | built in | Current line; custom release-note formats need a new constructor |
| 0.13.x | 25+ | 3.9.5+ | Atlassian 8.x | Superseded by 0.14.x |
| 0.12.x | 25+ | 3.9.5+ | Atlassian 8.x | Superseded by 0.14.x |
| 0.11.x | 25+ | 3.9.5+ | Atlassian 8.x | Superseded by 0.14.x |
| 0.10.x | 21+ | 3.9.5+ | Atlassian 7.x | Use 0.10.2 or later: **0.10.0 does not work** (goals fail to load) |
| 0.9.7  | 8+  | 3.x | Atlassian 5.2.x | Last 0.9 release on Maven Central |

Up to 0.13.x the Java requirement came from the Atlassian Jira REST client, which runs inside the Maven JVM. Since
0.14.0 the plugin talks to Jira's REST API with the JDK's own HTTP client, so it needs only Java 17.
**Documentation: <https://schrepfler.github.io/jira-maven-plugin/>**: usage, authentication (Jira Cloud and
Data Center), release notes, use with the Maven Release Plugin, and a reference page for every goal. It is built
from `src/site` and the goals' Javadoc with `./mvnw site`, and published with each release.

Parameter validation rules are listed in [PARAMETER_VALIDATION.md](PARAMETER_VALIDATION.md).

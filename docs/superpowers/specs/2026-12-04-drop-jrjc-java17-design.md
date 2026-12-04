# Drop the Atlassian Jira client, require Java 17

**Status:** draft for review (2026-12-04). **Target:** 0.14.0 on `develop`.

## Why

- Java 25 is required only because of the Atlassian Jira REST client (JRJC) 8 and its Atlassian libraries
  (atlassian-httpclient, atlassian-event, sal-api, atlassian-util-concurrent), which are all compiled for Java 25.
  The plugin's own code needs Java 16+, and Maven 4 itself needs Java 17.
- JRJC lags Jira. Cloud's new search (`/search/jql`) arrived only in JRJC 8, which is what forced Java 25. JRJC also
  rejects responses that lack fields it expects (`expand`, `names`, `schema`, `avatarUrls`), which the plugin never reads.
- A Java 17 minimum serves users on Java 17 and 21 from the current line. That could let the Java 21 line (0.10.x)
  reach end of life; that decision comes after this release.

## Compatibility to keep

The plugin makes six REST calls. All of them are part of the stable REST API v2, except Cloud's search:

| Call | Used by | Server / DC | Cloud |
|---|---|---|---|
| `GET /rest/api/2/project/{key}/versions` | create and release goals | yes | yes |
| `POST /rest/api/2/version` | create-new-jira-version | yes | yes |
| `PUT /rest/api/2/version/{id}` | release-jira-version | yes | yes |
| `PUT /rest/api/2/issue/{key}` | release-jira-version, `unresolvedIssues=move` | yes | yes |
| `GET /rest/api/2/search` (`startAt`, `maxResults`) | release notes, unresolved issues | yes | removed |
| `GET /rest/api/3/search/jql` (`nextPageToken`, `fields=*navigable`) | release notes, unresolved issues | no | yes |

- **Supported:** Jira Server 7.0 and later, Jira Data Center, and Jira Cloud. The choice between the two searches stays
  `jiraDeployment` (`auto`, `cloud`, `server`).
- **Authentication:** unchanged.
  - Basic: username and password, or a Cloud API token.
  - Bearer: a personal access token, Data Center 8.14 and later.
  - Credentials from `settings.xml`, including encrypted passwords.
- **Behaviour and parameters:** unchanged. Every goal and parameter works as in 0.13, including the error messages
  that tell users which setting to change.
- **Specifications:** written from the Cloud OpenAPI spec (`swagger-v3.v3.json`), the Data Center 10/11 OpenAPI
  files, and the WADL / HTML reference of older Server versions. Only the fields listed below are read.

## Java and dependencies

- `maven.compiler.release` drops from 25 to **17**.
- Remove `jira-rest-java-client-core` and `-api`, and everything they bring in: the Atlassian libraries, spring-core 7,
  Jettison and Fugue, plus the `atlassian-public` repository entries in the POM, so the build needs only Maven Central.
- HTTP: the JDK's `java.net.http.HttpClient`, so no new dependency.
  - Timeouts: 30 s to connect, and 60 s per request, configurable through new optional parameters.
  - Proxy: the JVM's default proxy selector, as today.
- JSON: Jackson 3 (`tools.jackson.core:jackson-databind` 3.3.0, Java 17), the plugin's only new runtime dependency.
- Test dependencies already allow Java 17: JUnit 6 needs 17; Mockito 5 and WireMock 3 need 11.
- CI builds and tests on JDK 17, 21 and 25.

## Design

New package `net.sigmalab.maven.plugin.jira.client`. Each unit is small and testable on its own:

| Unit | Responsibility |
|---|---|
| `JiraHttp` | Sends a request with the authentication header, the timeouts and `Accept: application/json`. Turns a non-2xx response into `JiraException(status, Jira's errorMessages and errors)`. |
| `JiraClient` | The six calls above as methods: `versions(project)`, `createVersion(...)`, `updateVersion(...)`, `setFixVersions(issueKey, versionIds)`, `search(jql, max, deployment)`. Paging lives here, moved from `IssueSearch`. |
| `JiraIssue`, `JiraVersion`, `JiraUser`, `NamedValue` | Immutable records with only the fields the plugin reads; missing fields are empty, not errors. |
| `JiraJson` | Maps JSON to those records. Custom fields are kept as Jackson `JsonNode`s, so `IssueColumns` renders them as today. |

Fields read from an issue: `key`, `summary`, `issuetype.name`, `status.name`, `priority.name`, `resolution.name`,
`assignee` and `reporter` (`displayName`, else `name`), `components[].name`, `labels`, `fixVersions[]` (`id`,
`name`), `created`, `updated`, `duedate`, and the requested `customfield_*`. Their display names come from `names`, requested with
`expand=names`, falling back to the field id when the response has no names.

The mojos use `JiraClient` in place of `JiraRestClient`. `AbstractJiraMojo` keeps the URL, project-key,
deployment and credential handling, and builds a `JiraClient` instead of `AsynchronousJiraRestClient`. Error
handling stays the same: a `JiraException` becomes the same `MojoExecutionException` messages as today, including the
classic-search hint for Cloud.

## Public API change

Custom release-note formats (a class named in `format`) extend `Generator`. Its constructor and getters use JRJC
types, so they change:

| Before (0.13) | After (0.14) |
|---|---|
| `Generator(JiraRestClient, Iterable<Issue>, String url, String before, String after)` | `Generator(Iterable<JiraIssue>, String url, String before, String after)` |
| `Issue` in `getIssues()`, `Column.text(Issue)` | `JiraIssue` |
| `protected IssueRestClient issueClient` | removed (no built-in format uses it) |

The plugin first looks for the new constructor. When a custom class has only the old one, the build fails with a
message saying how to update the class. The release notes and the site's "Release notes" page give a before/after
example. Built-in formats and their output do not change, and the existing expected-output tests prove that.

This is a breaking change in a minor release, which 0.x allows. It is not the 1.0 API freeze; that decision is kept
for later.

## Testing

- **WireMock tests:** `JiraOverHttpTest`, `ReleaseNoteColumnsTest`, `ReleaseNoteCommitsTest` and
  `ReleaseUnresolvedIssuesTest` already drive the goals over HTTP. They stay as they are and must pass unchanged,
  apart from imports, which shows the new client sends the same requests.
- **Old response shapes:** new fixtures cut down to the fields above, plus recorded shapes from Jira Server 7 and 8
  and Data Center 9 and 10 (no `expand`, `names` or `avatarUrls`, different date offsets, null priority). These show
  that missing fields do not fail the build.
- **Unit tests:** `JiraJson` and `JiraHttp` (status and error mapping, both kinds of authentication, timeouts).
- **Mockito tests:** the ones that mock `JiraRestClient` move to WireMock, or to a mocked `JiraClient`.
- **Real Jira:** an optional, manually run workflow starts the `atlassian/jira-software` Data Center image with an
  evaluation licence held in a repository secret. It runs the three goals once, against Data Center 10 or 11.
  Cloud is checked by hand against a free Cloud site before the release.
- **Invoker ITs:** `src/it` keeps loading the goals through Maven 3.9 and 4.0 on JDK 17.

## Delivery

- Built on `develop` as 0.14.0, in stages, each one green:
  1. The client, records and JSON, with tests.
  2. The mojos moved to the client.
  3. The formats and the API change.
  4. JRJC removed and the Java target lowered to 17.
- README and site: the versions table gains "0.14.x: Java 17+", and a migration note covers custom formats.
- After 0.14.0, revisit 0.10.x end of life.

## Out of scope

- New features, the 1.0 freeze, and Jira Server versions older than 7.0.
- Making the Maven 4 CI job required; that waits for Maven 4.0.0 final.

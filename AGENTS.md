# AGENTS.md

Guide for coding agents (and humans) working on this repository. User-facing documentation lives in `src/site`
(published to <https://schrepfler.github.io/jira-maven-plugin/>); this file covers how the project is built, released
and put together.

## What this is

A Maven plugin (`net.sigmalab.maven.plugins:jira-maven-plugin`, goal prefix `jira`) with three goals:
`create-new-jira-version`, `release-jira-version` and `generate-release-notes`. It runs inside the user's Maven JVM
and talks to Jira Cloud, Jira Server 7.0+ and Jira Data Center over the REST API.

- **Java 17** is the floor (`maven.compiler.release` 17, enforced). Don't use newer APIs; CI builds on 17, 21 and 25.
- **Maven 3.9.0** is the minimum, and Maven 4 (release candidates for now) is tested.
- **One runtime dependency:** Jackson 3 (`tools.jackson.core:jackson-databind`; packages are `tools.jackson.*`, not
  `com.fasterxml.jackson.*`). HTTP is the JDK's `java.net.http.HttpClient`. Think hard before adding a dependency:
  it runs in every user's build, and the old Atlassian client is why 0.11–0.13 needed Java 25.

## Build and test

```shell
./mvnw verify                      # compile, unit + WireMock tests, invoker ITs (src/it)
./mvnw test -Dtest=ReleaseNotesTest
./mvnw verify -Dinvoker.skip=true  # skip the invoker ITs
./mvnw verify site                 # docs site → target/site (test results + coverage need the verify)
./mvnw verify -Pintegration-tests -Djira.url=… -Djira.username=… -Djira.pat=… -Djira.projectKey=…   # real Jira, opt-in
```

The Maven wrapper pins Maven 3.9.5 (newer than the minimum). `.sdkmanrc` selects a JDK for local work; any JDK 17+ builds.

Test layers, all under `src/test/java/net/sigmalab/maven/plugin/jira/`:

| Package | What | Notes |
|---|---|---|
| `client` | `HttpJiraClient` / `JiraJson` against WireMock | Request shapes, lenient parsing, error mapping |
| `wiremock` | Whole goals over HTTP against WireMock | The contract with Jira: requests must not change unintentionally |
| `testClasses` | Goals with a mocked `JiraClient` (Mockito) | Parameters, validation, release-note output |
| `commits` | Conventional-commit parsing and git history (real temp git repos) | Needs `git` on PATH |
| `integration` | Real Jira, profile `integration-tests` only | Creates and deletes `IntegrationTest-*` versions |
| `src/it` | maven-invoker-plugin: loads the goals in real Maven builds | Catches Maven/Guice wiring failures unit tests can't (0.10.0 shipped with every goal broken) |

Built-in release-note formats have expected-output files in `src/test/resources/expectedReleaseNotes.*`; their
output must not change by accident. Release notes are rendered in memory and written only when complete, so a
failing format never truncates an existing file.

## Architecture

```
net.sigmalab.maven.plugin.jira
├── AbstractJiraMojo        base of every goal: parameters, settings.xml credentials, validation, client lifecycle, error mapping
├── CreateNewVersionMojo    create-new-jira-version
├── ReleaseVersionMojo      release-jira-version (+ unresolvedIssues: warn | fail | move | remove | ignore; pendingApprovals)
├── GenerateReleaseNotesMojo generate-release-notes
├── IssueSearch             JQL paging: Server /search (startAt) vs Cloud /search/jql (nextPageToken)
├── JiraUrl                 parses jiraURL (site root, /browse/KEY, project pages) → site root + project key
├── JiraCredentials, JiraConnectionConfig   who we are and where we connect
├── client/                 the Jira REST client (see below)
├── formats/                release-note writers: Generator (base), PlainText/MarkDown/Html, IssueColumns
└── commits/                conventional commits from git (CLI, no JGit): Git, CommitHistory, ConventionalCommit, CommitReport
```

- **Goal flow:** `AbstractJiraMojo.execute()` (final) applies `skip`, resolves `jiraURL` (defaulting to
  `<issueManagement>`), loads credentials from the `settingsKey` server in `settings.xml` (decrypted via
  `SettingsDecrypter`), validates, builds an `HttpJiraClient` unless one was injected (`setJiraClient`, used by
  tests), calls the goal's `doExecute(JiraClient)`, and closes the client. A `JiraException` becomes a
  `MojoExecutionException` with a hint for 401/403/404. Errors fail the build; never swallow them.
- **Client (`client/`):** `JiraClient` is a small interface with exactly the calls the goals need. `HttpJiraClient`
  implements it, and the requests match what the old Atlassian client sent: `rest/api/latest/project/{key}`,
  `POST rest/api/latest/version`, `PUT rest/api/latest/version/{id}` (release, and the description alone for
  `updateVersionDescription`: Jira leaves fields missing from a PUT as they are), `PUT rest/api/latest/issue/{key}`,
  `rest/api/latest/search` and `rest/api/latest/search/jql`. `JiraJson` parses **leniently**: a missing or null field
  becomes null or empty, never an error, because Jira versions differ. Keep it that way.
- **Jira Cloud GraphQL (read-only):** `release-jira-version` asks whether a version may be released
  (`releaseApprovalState`): `GET _edge/tenant_info` (cloud id), then `POST gateway/api/graphql` for
  `tenantContexts { activationIdByProduct(product: "jira") }` and `jira.versionById(id: <version ARI>)`. Use only
  fields that need no `X-ExperimentalApi` header; experimental ones (`stageInfo`) are optional, with a retry
  without them. Failures warn and the release goes on as before. Tested against WireMock only: that the gateway
  accepts Basic auth with an API token is documented by Atlassian's schema but not yet checked on a real site.
  Everything else the gateway offers for releases (stages, approvers, driver, rich-text section, Jira's own release
  notes), with ideas for using it, is in issue #428.
- **Requests go to `jiraURL` only.** Jira's `self` links come from its base-URL setting, which may name another
  host behind a reverse proxy; never send the Authorization header to a URL taken from a response.
- **Proxy:** the active `settings.xml` proxy for the Jira URL (`AbstractJiraMojo.settingsProxy`), else the JVM's.
- **Idempotent goals:** a version that exists is not created again, and a released version is not released again
  (its date and issues stay as they are). Builds get re-run; keep it that way.
- **Authentication:** username + password → Basic; username + token → Basic (Jira Cloud API token); token alone →
  Bearer (Data Center PAT). Password and token together is an error.
- **Cloud vs Server search:** `jiraDeployment` = `auto` (default), `cloud` or `server`. `auto` treats
  `*.atlassian.net` / `*.jira.com` as Cloud. Anything else tries the classic search first, and on Jira's "this API
  has been removed" answer switches to Cloud's `/search/jql` for the rest of the goal.
- **Public API:** custom release-note formats are classes named in `format` that extend `formats.Generator`. Its
  constructor `(Iterable<JiraIssue>, String jiraUrl, String beforeText, String afterText)`, its abstract methods and
  the records `JiraIssue`, `JiraUser`, `JiraVersion`, `JiraField` are API: changing them breaks users. Under 1.0 that's
  allowed in a minor release, but call it out (`feat!:` / `BREAKING CHANGE:`) and document the migration in
  `src/site/markdown/release-notes.md`. Before 1.0 the plan is to move `JiraClient`, `HttpJiraClient`, `SearchPage`
  and `JiraException` into an internal package.
- **Goal parameters** are documented by their Javadoc, which generates the site's goal reference pages. Keep the
  Javadoc, `src/site/markdown/*.md`, `PARAMETER_VALIDATION.md` and the README versions table consistent with
  behaviour changes.

Design specs and implementation plans for larger changes live in `docs/superpowers/specs` and `docs/superpowers/plans`.

## Branches and versions

Gitflow, under 1.0:

| Branch | Holds | Version |
|---|---|---|
| `develop` | the current line (0.15.x) | `X.Y.Z-SNAPSHOT`; PRs target it |
| `master` | the latest release; only ever moved to a release tag | release version |
| `support/0.10.x` | the Java 21 line, still maintained | `0.10.N-SNAPSHOT` |

- Fixes for 0.10.x go on `support/0.10.x` and are merged forward into `develop`.
- A new Java baseline, or a breaking change, means a minor version bump while under 1.0.
- `master`, `develop` and `support/0.10.x` are protected: checks **"Maven 3.9.5"** and **"Maven 3.10.2"** are
  required, so don't rename those jobs in `.github/workflows/maven.yml`. No force-pushes.
- Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/) (`feat:`, `fix:`, `docs:`,
  `ci:`, `build:`, `release:`, `feat!:` for breaking changes). The plugin's own commit-aware release notes rely on it.

## CI and release

Workflows in `.github/workflows/`:

| Workflow | Trigger | Does |
|---|---|---|
| `maven.yml` (Java CI with Maven) | push / PR to master, develop, support/** | `mvn verify`: Maven 3.9.0 and 3.9.5 on JDK 17, 3.10.2 on JDK 25, JDK 21, Maven 4 RC on JDK 17 (non-blocking) |
| `maven-snapshot.yml` | push to develop, support/** | publishes `-SNAPSHOT`s to Central's snapshot repo (maven-deploy-plugin; central-publishing-maven-plugin NPEs on snapshots) |
| `maven-publish.yml` (Maven Package) | GitHub release published | signs and publishes to Maven Central via the Central Portal; a manual run is a validate-only dry run |
| `site.yml` | GitHub release published | publishes the site to GitHub Pages, only for the latest release |

Releasing version `X.Y.Z` from `develop` (the maintainer does this; agents only with explicit approval, since it
publishes to Maven Central irreversibly):

```shell
./mvnw versions:set -DnewVersion=X.Y.Z -DgenerateBackupPoms=false
./mvnw -Prelease -Dgpg.skip=true -DskipUpload=true clean deploy   # local rehearsal: everything but signing/upload
git commit -am "release: X.Y.Z" && git tag -a vX.Y.Z -m "X.Y.Z"
git push origin develop vX.Y.Z
git push origin 'vX.Y.Z^{commit}:refs/heads/master'
gh release create vX.Y.Z --verify-tag --notes-file notes.md --latest   # triggers publish + site
./mvnw versions:set -DnewVersion=X.Y.(Z+1)-SNAPSHOT -DgenerateBackupPoms=false
git commit -am "build: Prepare next development version X.Y.(Z+1)-SNAPSHOT" && git push origin develop
```

- The tag must be `v` + the POM version, without `-SNAPSHOT`; `maven-publish.yml` refuses anything else.
- A 0.10.x release is made the same way from `support/0.10.x`, without `--latest` and without moving `master`.
- After publishing, check the artifact from Central in a project with an empty local repository
  (`-Dmaven.repo.local=…`), on the minimum Java and Maven.
- Release notes lead with requirements (Java/Maven) and any breaking change, then New / Improved / Fixed.

## Gotchas

- **Credentials:** never print or commit Jira tokens, Central tokens or GPG keys. Repository secrets:
  `OSSRH_USERNAME`, `OSSRH_TOKEN`, `OSSRH_GPG_SECRET_KEY`, `OSSRH_GPG_SECRET_KEY_PASSWORD`.
- **Site:** keep `maven-site-plugin` on 3.22.x; 4.0.0-M16 fails with Fluido 2.1 (Guice null injection). Reports:
  goal reference (plugin-report), project info and dependencies, Javadoc of the public API only (list the files in
  the javadoc report's `sourceFileIncludes` when that API grows), Surefire results and JaCoCo coverage. The last two
  read the preceding `verify`, so `site` alone shows them empty.
- **SBOM:** CycloneDX `makeBom` attaches `-cyclonedx.json`/`.xml` to every release (`skipNotDeployed=false`:
  plugin 2.9.1 skipped it under central-publishing, so releases up to 0.14.0 have none). The site links to it.
- **Third-party licenses:** license-maven-plugin `add-third-party` writes `META-INF/THIRD-PARTY.txt` into the jar
  (compile/runtime dependencies only) and fails the build if a dependency declares no license.
- **Jira Cloud** removed the classic `/search` (410 Gone); `/search/jql` pages with `nextPageToken` and reports no
  total.
- **`format`:** a bare name means a class in `net.sigmalab.maven.plugin.jira.formats`; a name with a dot is a full
  class name.
- **Commits in release notes** read git history with the `git` CLI; in CI the checkout needs full history
  (`fetch-depth: 0`). Git problems only produce a warning.

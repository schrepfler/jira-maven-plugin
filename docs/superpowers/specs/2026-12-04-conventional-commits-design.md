# Conventional commits in release notes: design

Status: approved in discussion on 2026-12-04, target release 0.13.0 (`develop` only).

## Goal

`generate-release-notes` can add what actually shipped, read from git, to what was planned in Jira. It lists the
release's [conventional commits](https://www.conventionalcommits.org/en/v1.0.0/) by type, links them to the Jira
issues they mention, and reports the gaps between the two.

## Behaviour

Off by default. With `commits=true` the release notes contain, in the chosen format:

1. The Jira issue table, unchanged.
2. Commit sections, in this order, each omitted when empty:
   - **Breaking changes**: commits of any type marked with `!` or carrying a `BREAKING CHANGE:` / `BREAKING-CHANGE:`
     footer. A breaking commit appears only here, not also under its type.
   - One section per entry of `commitSections`, in configured order (default `feat` → Features, `fix` → Fixes,
     `perf` → Performance).
3. **Gaps**, omitted when both lists are empty:
   - *Issues without a commit*: Jira issues from the search that no commit in the range mentions.
   - *Commits without an issue*: commits shown in the sections above that mention no issue of the configured project.
4. `afterText`, as before.

Each commit is shown as `type(scope)!: description (KEY-1, KEY-2) shortHash`. In Markdown and HTML, issue keys link to
`<jira root>/browse/KEY`. The short hash links to the commit when `${project.scm.url}` is a `github.com` or GitLab
URL (`<url>/commit/<hash>`, or `/-/commit/<hash>` for GitLab); otherwise it is plain text.

Commits listed:

- The range is `<since>..HEAD`. `since` is `commitsSince` when set (any tag, branch or SHA). Otherwise it is the most
  recent tag matching `commitTagPattern`, found by `git describe`, ignoring tags that point at HEAD. That way building
  from the release tag itself still finds the previous release. With no such tag, the range is all of HEAD's history.
- Merge commits are skipped (`--no-merges`).
- Within each section commits are listed newest first, as `git log` lists them.
- Non-conventional commits and commits of types without a section (chore, docs, refactor, test, build, ci, style...)
  are not shown and do not count as gaps. The log reports how many commits were read, shown and skipped.

Issue keys: `\bKEY-\d+\b` where KEY is the configured project key (case-sensitive), searched in the whole message
(subject, body and footers). `KEY-1` does not match inside `KEY-12`. Each key appears once per commit, in order of
first appearance.

Conventional header: `^(?<type>[A-Za-z]+)(\((?<scope>[^()\r\n]*)\))?(?<breaking>!)?: (?<description>.+)$` on the
first line. The type is matched case-insensitively against `commitSections`.

## Parameters (generate-release-notes)

| Parameter | Property | Default | Meaning |
|---|---|---|---|
| `commits` | `jira.releaseNotes.commits` | `false` | Turns the feature on |
| `commitsSince` | `jira.releaseNotes.commitsSince` | (previous tag) | Start of the range, overriding tag detection |
| `commitTagPattern` | `jira.releaseNotes.commitTagPattern` | `v*` | `git describe --match` glob for release tags |
| `commitSections` | `jira.releaseNotes.commitSections` | `feat=Features, fix=Fixes, perf=Performance` | Ordered list of `type=Title` entries (a list rather than a map: Maven does not keep map parameters in order, and a list also works with `-D`) |

Validation when `commits=true` (fails before Jira or git is contacted): every `commitSections` entry is `type=Title`
with neither side blank, the type is not `breaking`, and `commitTagPattern` is not blank.

## Components

New package `net.sigmalab.maven.plugin.jira.commits`:

| Class | Responsibility | Depends on |
|---|---|---|
| `Git` | Runs `git -C <basedir> <args>` and returns stdout. A non-zero exit or a missing `git` becomes a `GitException` carrying stderr. | `ProcessBuilder` |
| `CommitHistory` | `previousTag(pattern)`, `isShallow()`, and `commits(since)` (via `git log --no-merges --format=%H%x1f%B%x1e`). Returns raw `(hash, message)` pairs. | `Git` |
| `ConventionalCommit` | `parse(hash, message, projectKey)` → `Optional<ConventionalCommit>` with type, scope, breaking, description, issue keys, short hash. | none |
| `CommitReport` | `of(commits, jiraIssueKeys, sections)` → ordered sections (`title`, commits) plus the two gap lists | none |

The mojo builds the report after the Jira search, only when `commits=true`, and passes it to the generator through
`Generator.setCommitReport(report)`. `Generator.output` prints it after the Jira table(s) and before `afterText`, using
two new non-abstract methods with plain-text defaults:

- `addCommitSection(String title, List<ConventionalCommit> commits)`
- `addCommitGaps(List<String> issuesWithoutCommit, List<ConventionalCommit> commitsWithoutIssue)`

`PlainTextGenerator`, `MarkDownGenerator` and `HtmlGenerator` override them, with their own markup and escaping. Custom
generators keep working unchanged and get the plain-text rendering.

The base directory is `${project.basedir}`, injected read-only, and the SCM URL is `${project.scm.url}`.

## Error handling

The commit sections are an extra, so git problems never fail the build. Each of these logs a warning, and the release
notes are written without commit sections:

- `git` is not installed or not on the PATH;
- the base directory is not in a git work tree;
- `commitsSince` does not resolve, or any other git command fails (the warning includes git's stderr).

A shallow clone (`git rev-parse --is-shallow-repository` is `true`) gets a warning that history may be incomplete,
with a hint to fetch full history (for example `actions/checkout` with `fetch-depth: 0`). Sections are still written
from the commits available.

## Testing

- `ConventionalCommitTest`:
  - type, scope, `!`, both breaking footers, multi-line bodies, non-conventional messages (`Merge…`,
    `WIP`, no colon);
  - keys: several per commit, repeated, `KEY-1` vs `KEY-12`, other projects' keys ignored.
- `CommitHistoryTest`, on real repositories built in `@TempDir` with the `git` CLI (skipped with an assumption if
  `git` is unavailable):
  - previous tag found, including when HEAD is tagged;
  - `commitTagPattern` honoured;
  - no tag → full history;
  - merges skipped; `commitsSince` with a SHA;
  - shallow detection via `git clone --depth 1 file://...`.
- `CommitReportTest`: section order, breaking first and only once, gaps in both directions, empty sections omitted.
- Output tests per format (escaping, links with and without a GitHub SCM URL), and an end-to-end test running the goal
  against WireMock Jira plus a temp git repository.
- The existing tests and expected-output files stay unchanged (feature off by default).

## Delivery

- `develop`, released as 0.13.0. `support/0.10.x` does not get it.
- Site: a "Commits" section on the Release notes page, covering the parameters and the CI fetch-depth note.
  PARAMETER_VALIDATION.md gets the new validation rule.

## Out of scope

Computing the next version from commits; checking commit messages; release notes from commits without Jira;
Maven SCM providers other than git.

# Jira Maven Plugin Parameter Validation

This document describes the parameter validation implemented in the Jira Maven Plugin.

## Overview

The Jira Maven Plugin performs validation of all parameters to ensure they are properly set before executing operations against a Jira instance. This validation helps prevent runtime errors and provides clear error messages when required parameters are missing or invalid.

## Common Parameter Validation

The following parameters are validated in all Mojos through the `AbstractJiraMojo` class:

| Parameter | Validation | Error Message |
|-----------|------------|---------------|
| `jiraURL` | Not null or empty | "JIRA URL is required. Please set jiraURL parameter." |
| `jiraProjectKey` | Not null or empty | "JIRA Project Key is required. Please set jiraProjectKey parameter." |
| `jiraUsername` | Required with a password; optional with a personal access token | "JIRA Username is required when authenticating with a password" |
| `jiraPassword` | Not null or empty when no personal access token is provided | "JIRA Password is required when no Personal Access Token is provided" |
| `jiraPersonalAccessToken` | Not used together with a password | "Both password and Personal Access Token provided. Please use only one authentication method" |

### Jira URL and deployment

`jiraURL` can be the site root (`https://jira.example.com`, or with a context path such as `https://example.com/jira`) or a link to the project. The project key is taken from the link when `jiraProjectKey` is not set:

| Link | Example |
|------|---------|
| Issue browser | `https://jira.example.com/browse/KEY` |
| Server / Data Center project page | `https://jira.example.com/projects/KEY/summary` |
| Jira Cloud project page | `https://example.atlassian.net/jira/software/projects/KEY/boards/1` |

Issue links in release notes always point to `<site root>/browse/<issue key>`.

`jiraDeployment` (`-Djira.deployment`) selects the search API used by `generate-release-notes` and the unresolved-issues check. Jira Cloud has removed the classic search endpoint:

| Value | Meaning |
|-------|---------|
| `auto` (default) | Jira Cloud for `*.atlassian.net` and `*.jira.com` hosts; otherwise the classic search is tried first, and Cloud's search when Jira says the classic one is removed |
| `cloud` | Jira Cloud, e.g. on a custom domain |
| `server` | Jira Server / Data Center |

An unknown value fails validation.

A missing `jiraURL` fails with "JIRA URL is required: set <jiraURL> in the plugin configuration, or <issueManagement><url> in the POM". When `jiraURL` comes from `<issueManagement><url>` and `<issueManagement><system>` is set to something other than Jira, the build logs a warning and continues.

## Authentication

The plugin picks the authentication scheme from the credentials it is given:

| Credentials | Sent as | Use for |
|-------------|---------|---------|
| `jiraUsername` + `jiraPassword` | HTTP Basic | Jira Server / Data Center with a password |
| `jiraUsername` + `jiraPersonalAccessToken` | HTTP Basic, token as password | Jira Cloud: account e-mail + [API token](https://id.atlassian.com/manage-profile/security/api-tokens) |
| `jiraPersonalAccessToken` only | `Authorization: Bearer <token>` | Jira Data Center / Server personal access tokens |

The validation ensures:
- Only one secret is used: a password or a personal access token, not both
- A password always comes with a username

### Credentials in settings.xml

Credentials can live in `~/.m2/settings.xml` instead of the POM. The server is looked up by `settingsKey`
(default: the `jiraURL`). Values encrypted with `mvn --encrypt-password` are decrypted.

```xml
<server>
  <id>my-jira</id>
  <!-- optional with a token: leave out for a Data Center bearer token -->
  <username>me@example.com</username>
  <!-- either a password ... -->
  <password>{encrypted-password}</password>
  <!-- ... or a personal access token; it takes precedence over <password> -->
  <configuration>
    <jiraPersonalAccessToken>{encrypted-token}</jiraPersonalAccessToken>
  </configuration>
</server>
```

Values set in the POM or on the command line take precedence over settings.xml.

### Errors from Jira

A failed Jira request fails the build with the HTTP status and, for 401, 403 and 404, a hint
(credentials, permissions, URL and project key).

### Skipping

All goals can be skipped with `<skip>true</skip>` or `-Djira.skip=true`; no other parameter is needed then.

## Mojo-Specific Validation

### CreateNewVersionMojo

| Parameter | Validation | Error Message |
|-----------|------------|---------------|
| `developmentVersion` | Not null or empty | "Development version is required. Please set developmentVersion parameter." |
| `finalName` | Not null or empty when `finalNameUsedForVersion` is true | "Final name is required when finalNameUsedForVersion is true. Please set finalName parameter." |
| `versionStartDate` | `today` (default), `none`, or a date as `yyyy-MM-dd`; checked before Jira is contacted. If Jira refuses the start date (400), the version is created without one, with a warning | "versionStartDate must be today, none or a date as yyyy-MM-dd, not [...]." |

### ReleaseVersionMojo

| Parameter | Validation | Error Message |
|-----------|------------|---------------|
| `releaseVersion` | Not null or empty when `autoDiscoverLatestRelease` is false | "Release version is required when autoDiscoverLatestRelease is false. Please set releaseVersion parameter." |
| Version existence | Checks if the specified version exists | "Version '[version]' not found in JIRA. Please check the version exists." |
| Unreleased version | Checks if there's an unreleased version when auto-discovering | "No unreleased version found to release. Please create a version first." |
| `unresolvedIssues` | `warn`, `fail`, `move`, `remove` or `ignore` (case-insensitive), checked before Jira is contacted | "Unknown unresolvedIssues '...'. Use warn, fail, move, remove or ignore." |
| `pendingApprovals` | `wait` (default), `fail` or `ignore` (case-insensitive), checked before Jira is contacted | "Unknown pendingApprovals '...'. Use wait, fail or ignore." |
| Jira Cloud holds the release back, `fail` | Jira Cloud says the version can be released | "Jira holds back the release of [version]: [reason]. The version stays unreleased; ..." |
| Unresolved issues, `fail` | The version has no unresolved issues | "[version] has N unresolved issue(s): KEY-1, ... Resolve or move them, or set unresolvedIssues to warn or move." |
| `moveUnresolvedTo`, `move` | Exists, is not released and is not the version being released; without it, an unreleased version follows | "Version '...' (moveUnresolvedTo) not found in Jira" / "Cannot move unresolved issues to '...': it is already released" / "there is no unreleased version after ..." |

### GenerateReleaseNotesMojo

| Parameter | Validation | Error Message |
|-----------|------------|---------------|
| `releaseVersion` | Not null or empty | "Release version is required. Please set releaseVersion parameter." |
| `jqlTemplate` | Not null or empty | "JQL template is required. Please set jqlTemplate parameter." |
| `maxIssues` | Greater than zero | "Maximum number of issues must be greater than zero. Please set a valid maxIssues parameter." |
| `targetFile` | Defaults to `releaseNotes.txt`, `.md` or `.html` (matching `format`) in the build directory | "Target file is required. Please set targetFile parameter." |
| `format` | Not null or empty | "Format is required. Please set format parameter." |
| Output file | Checks if target file is a directory | "Target release note filename already exists and is a directory" |
| `columns` | Known column names or `customfield_NNNNN` | "Unknown release-notes column(s) [...]" |
| `groupBy` | Same names as `columns`, or `none` | "Unknown release-notes column(s) [...]" |
| `commitSections` (with `commits`) | Each entry `type=Title`, neither blank, type not `breaking` | "Invalid commitSections entry '...'" / "commitSections cannot use the type 'breaking'..." |
| `commitTagPattern` (with `commits`) | Not blank | "commitTagPattern must not be empty, for example v*." |
| `updateVersionDescription` (default true) | Never fails the build: a missing version, no permission or a refused description only warn, after the file is written | "Version [version] does not exist in Jira project [key], so the release notes are not written into its description." / "Could not write the release notes into the description of version ..." |

#### Columns and grouping

`columns` (`-Djira.releaseNotes.columns=key,type,summary`) chooses the fields shown for each issue by the
built-in formats, in order. The default is `key, summary`.

| Column | Shows |
|--------|-------|
| `key` | Issue key, linked to the issue (Markdown, HTML) |
| `summary`, `type`, `status`, `priority`, `resolution` | The field's name |
| `assignee`, `reporter` | Display name |
| `components`, `labels`, `fixVersions` | Comma-separated names |
| `created`, `updated`, `due` | Date, `yyyy-MM-dd` |
| `customfield_10010` | A custom field by id: option values and user names, comma-separated for lists. Its heading is the field's name in Jira. |

`groupBy` (`-Djira.releaseNotes.groupBy=type`) splits the release notes into one section per value of a column,
for example Bug, Story and Task. Sections appear in the order their first issue was found; issues with an
empty value go under `(none)`.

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

## Testing

Parameter validation is tested in the `ParameterValidationTest` class, which verifies that appropriate exceptions are thrown when required parameters are missing or invalid.

## Best Practices

When using the Jira Maven Plugin:

1. Always provide all required parameters
2. Use only one authentication method (either password or PAT)
3. Check error messages carefully when validation fails
4. Set parameters in your POM file or through Maven properties
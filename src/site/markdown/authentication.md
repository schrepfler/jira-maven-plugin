# Authentication

| Credentials | Sent as | Use for |
|-------------|---------|---------|
| `jiraUsername` + `jiraPersonalAccessToken` | HTTP Basic | **Jira Cloud**: your account e-mail and an [API token](https://id.atlassian.com/manage-profile/security/api-tokens) |
| `jiraPersonalAccessToken` only | `Authorization: Bearer` | **Jira Data Center / Server** [personal access tokens](https://confluence.atlassian.com/enterprise/using-personal-access-tokens-1026032365.html) |
| `jiraUsername` + `jiraPassword` | HTTP Basic | Jira Server / Data Center with a password |

Setting both a password and a token is an error.

## Credentials in settings.xml

Keep credentials out of the POM: put them in a `<server>` of your `~/.m2/settings.xml` and point
`settingsKey` at its id (when `settingsKey` is not set, the `jiraURL` is used as the id).

```xml
<servers>
  <!-- Jira Cloud: e-mail + API token -->
  <server>
    <id>jira</id>
    <username>you@example.com</username>
    <configuration>
      <jiraPersonalAccessToken>{encrypted-token}</jiraPersonalAccessToken>
    </configuration>
  </server>

  <!-- Jira Data Center: personal access token only (sent as Bearer) -->
  <server>
    <id>jira-dc</id>
    <configuration>
      <jiraPersonalAccessToken>{encrypted-token}</jiraPersonalAccessToken>
    </configuration>
  </server>

  <!-- Jira Server: username + password -->
  <server>
    <id>jira-server</id>
    <username>bob</username>
    <password>{encrypted-password}</password>
  </server>
</servers>
```

- A `jiraPersonalAccessToken` in the server's `<configuration>` takes precedence over its `<password>`.
- Values encrypted with `mvn --encrypt-password` are decrypted by Maven.
- Values set in the POM are not overridden by `settings.xml`.

In CI, a `settings.xml` written from secrets works the same way.

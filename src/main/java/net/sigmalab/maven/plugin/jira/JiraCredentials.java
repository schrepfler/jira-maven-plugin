package net.sigmalab.maven.plugin.jira;

import java.util.Optional;

/**
 * Validated Jira credentials. Supported combinations:
 * <ul>
 * <li>username + password: HTTP Basic authentication;</li>
 * <li>username + personal access token: HTTP Basic authentication with the token as password
 * (Jira Cloud API tokens);</li>
 * <li>personal access token only: {@code Authorization: Bearer} (Jira Data Center / Server
 * personal access tokens).</li>
 * </ul>
 */
public final class JiraCredentials {
    private final Optional<String> username;
    private final Optional<String> password;
    private final Optional<String> personalAccessToken;

    private JiraCredentials(Optional<String> username, Optional<String> password, Optional<String> personalAccessToken) {
        this.username = username;
        this.password = password;
        this.personalAccessToken = personalAccessToken;
        validate();
    }

    public static JiraCredentials of(String username, String password, String personalAccessToken) {
        return new JiraCredentials(nonBlank(username), nonBlank(password), nonBlank(personalAccessToken));
    }

    private static Optional<String> nonBlank(String value) {
        return Optional.ofNullable(value).filter(s -> !s.trim().isEmpty());
    }

    private void validate() {
        boolean hasPassword = password.isPresent();
        boolean hasPAT = personalAccessToken.isPresent();
        if (hasPassword && hasPAT) {
            throw new IllegalArgumentException("Both password and Personal Access Token provided. Please use only one authentication method");
        }
        if (!hasPAT && !username.isPresent()) {
            throw new IllegalArgumentException("JIRA Username is required when authenticating with a password");
        }
        if (!hasPassword && !hasPAT) {
            throw new IllegalArgumentException("JIRA Password is required when no Personal Access Token is provided");
        }
    }

    /** @return true when the token is to be sent as a bearer token (a token without a username). */
    public boolean usesBearerToken() {
        return personalAccessToken.isPresent() && !username.isPresent();
    }

    public Optional<String> getUsername() { return username; }
    public Optional<String> getPassword() { return password; }
    public Optional<String> getPersonalAccessToken() { return personalAccessToken; }
}

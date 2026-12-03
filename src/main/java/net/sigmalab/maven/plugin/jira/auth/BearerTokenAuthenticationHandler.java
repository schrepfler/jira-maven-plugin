package net.sigmalab.maven.plugin.jira.auth;

import java.util.Objects;

import com.atlassian.httpclient.api.Request;
import com.atlassian.jira.rest.client.api.AuthenticationHandler;

/**
 * Authenticates with a Jira Data Center / Server personal access token, sent as
 * {@code Authorization: Bearer <token>}.
 * <p>
 * Jira Cloud API tokens are not bearer tokens: Cloud expects HTTP Basic authentication with the
 * account e-mail as username and the API token as password.
 */
public class BearerTokenAuthenticationHandler implements AuthenticationHandler {

    private static final String AUTHORIZATION_HEADER = "Authorization";

    private final String token;

    public BearerTokenAuthenticationHandler(final String token) {
        this.token = Objects.requireNonNull(token, "token");
    }

    @Override
    public void configure(final Request.Builder builder) {
        builder.setHeader(AUTHORIZATION_HEADER, "Bearer " + token);
    }
}

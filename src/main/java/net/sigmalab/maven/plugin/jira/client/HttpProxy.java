package net.sigmalab.maven.plugin.jira.client;

import java.util.Objects;

/**
 * An HTTP proxy to reach Jira through.
 *
 * @param username null when the proxy needs no authentication
 */
public record HttpProxy(String host, int port, String username, String password) {

    public HttpProxy {
        Objects.requireNonNull(host, "host");
    }

    @Override
    public String toString() {
        return host + ":" + port + ( username != null ? " (as " + username + ")" : "" );
    }
}

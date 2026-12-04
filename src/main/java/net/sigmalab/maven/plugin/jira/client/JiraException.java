package net.sigmalab.maven.plugin.jira.client;

import java.util.OptionalInt;

/** A Jira REST call failed: an error status from Jira, or no answer at all. */
public class JiraException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final Integer status;

    /** Jira answered with an error status; the message carries Jira's error messages. */
    public JiraException(int status, String message) {
        super(message);
        this.status = status;
    }

    /** Jira could not be reached, or its answer could not be read. */
    public JiraException(String message, Throwable cause) {
        super(message, cause);
        this.status = null;
    }

    /** The HTTP status Jira answered with, if it answered. */
    public OptionalInt status() {
        return status != null ? OptionalInt.of(status) : OptionalInt.empty();
    }
}

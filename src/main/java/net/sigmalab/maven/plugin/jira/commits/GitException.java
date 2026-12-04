package net.sigmalab.maven.plugin.jira.commits;

/** git is unavailable, or a git command failed; the message carries git's error output. */
public class GitException extends Exception {

    private static final long serialVersionUID = 1L;

    public GitException(String message) {
        super(message);
    }

    public GitException(String message, Throwable cause) {
        super(message, cause);
    }
}

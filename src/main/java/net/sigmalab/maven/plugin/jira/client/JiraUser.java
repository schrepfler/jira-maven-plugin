package net.sigmalab.maven.plugin.jira.client;

/** A user as an issue field shows it: login name (absent on Jira Cloud) and display name. */
public record JiraUser(String name, String displayName) {

    /** The display name, or the login name when there is none. */
    public String display() {
        return displayName != null && !displayName.isEmpty() ? displayName : name != null ? name : "";
    }
}

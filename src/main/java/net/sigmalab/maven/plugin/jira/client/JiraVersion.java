package net.sigmalab.maven.plugin.jira.client;

import java.net.URI;
import java.time.LocalDate;

/**
 * A project version, as Jira describes it.
 *
 * @param self the version's REST URL, used to update it
 * @param releaseDate null when not set
 */
public record JiraVersion(Long id, String name, String description, boolean released, boolean archived,
        LocalDate releaseDate, URI self) {

    public JiraVersion {
        name = name != null ? name : "";
    }
}

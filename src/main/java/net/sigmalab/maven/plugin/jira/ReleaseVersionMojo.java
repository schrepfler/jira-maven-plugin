package net.sigmalab.maven.plugin.jira;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.RestClientException;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.IssueFieldId;
import com.atlassian.jira.rest.client.api.domain.Version;
import com.atlassian.jira.rest.client.api.domain.input.ComplexIssueInputFieldValue;
import com.atlassian.jira.rest.client.api.domain.input.FieldInput;
import com.atlassian.jira.rest.client.api.domain.input.IssueInput;
import com.atlassian.jira.rest.client.api.domain.input.VersionInputBuilder;

/**
 * Goal that releases a version in a JIRA project. NOTE: API access must be
 * enabled in your JIRA installation. Check JIRA docs for more info.
 * 
 * @author George Gastaldi
 * @author dgrierso
 */
@Mojo(name = "release-jira-version", defaultPhase = LifecyclePhase.DEPLOY)
public class ReleaseVersionMojo extends AbstractJiraMojo {

    /**
     * Released Version
     */
    @Parameter(defaultValue = "${project.version}")
    private String releaseVersion;

    /**
     * Auto Discover latest release and release it.
     */
    @Parameter(defaultValue = "false")
    private boolean autoDiscoverLatestRelease;

    /** Most unresolved issues looked at; with fail or move, more than this fails before anything changes. */
    static final int MAX_UNRESOLVED = 1000;

    /**
     * What to do with issues of the version that are not resolved yet, as Jira's release dialog asks:
     * <ul>
     * <li>{@code warn} (default): list them in a warning and release the version anyway;</li>
     * <li>{@code fail}: fail the build and leave the version unreleased;</li>
     * <li>{@code move}: move them to {@code moveUnresolvedTo}, by default the next unreleased version, then
     * release;</li>
     * <li>{@code ignore}: do not look for them.</li>
     * </ul>
     */
    @Parameter(property = "jira.release.unresolvedIssues", defaultValue = "warn")
    private String unresolvedIssues = "warn";

    /**
     * With {@code unresolvedIssues=move}: the version to move unresolved issues to. By default, the first unreleased
     * version that follows the released one in the project's version order.
     */
    @Parameter(property = "jira.release.moveUnresolvedTo")
    private String moveUnresolvedTo;

    private enum UnresolvedMode {
        WARN, FAIL, MOVE, IGNORE
    }

    /**
     * Validates the specific parameters for this mojo
     * 
     * @throws MojoFailureException if validation fails
     */
    private void validateMojoParameters() throws MojoFailureException {
        // If not auto-discovering, releaseVersion is required
        if (!autoDiscoverLatestRelease && (releaseVersion == null || releaseVersion.trim().isEmpty())) {
            throw new MojoFailureException("Release version is required when autoDiscoverLatestRelease is false. Please set releaseVersion parameter.");
        }
        unresolvedMode();
    }

    private UnresolvedMode unresolvedMode() throws MojoFailureException {
        String mode = unresolvedIssues == null || unresolvedIssues.trim().isEmpty() ? "warn" : unresolvedIssues.trim();
        try {
            return UnresolvedMode.valueOf(mode.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new MojoFailureException("Unknown unresolvedIssues '" + mode + "'. Use warn, fail, move or ignore.");
        }
    }

    @Override
    public void doExecute(JiraRestClient jiraRestClient) throws MojoFailureException {
        // Validate mojo-specific parameters
        validateMojoParameters();
        
        Iterable<Version> versions = getProjectVersions(jiraRestClient);
        String versionName = ( releaseVersion != null ? releaseVersion.replace("-SNAPSHOT", "") : null );
        Version thisReleaseVersion = ( autoDiscoverLatestRelease ? calculateLatestReleaseVersion(versions)
                                                                 : findVersion(versions, versionName) );

        if ( thisReleaseVersion != null ) {
            getLog().debug("Releasing Version " + thisReleaseVersion.getName());

            handleUnresolvedIssues(jiraRestClient, versions, thisReleaseVersion);
            markVersionAsReleased(jiraRestClient, thisReleaseVersion);
        } else {
            if (autoDiscoverLatestRelease) {
                throw new MojoFailureException("No unreleased version found to release. Please create a version first.");
            } else {
                throw new MojoFailureException("Version '" + versionName + "' not found in JIRA. Please check the version exists.");
            }
        }
    }

    /** Warns about, fails on, or moves the version's unresolved issues, according to {@link #unresolvedIssues}. */
    private void handleUnresolvedIssues(JiraRestClient restClient, Iterable<Version> versions, Version version)
            throws MojoFailureException {
        UnresolvedMode mode = unresolvedMode();
        if ( mode == UnresolvedMode.IGNORE ) {
            return;
        }
        String jql = "project = \"" + getJiraProjectKey().replace("\"", "\\\"") + "\" AND fixVersion = "
                + version.getId() + " AND resolution IS EMPTY";
        IssueSearch.Found found;
        try {
            found = searchIssues(restClient, jql, MAX_UNRESOLVED);
        } catch (RestClientException | MojoFailureException e) {
            if ( mode == UnresolvedMode.WARN ) {
                getLog().warn("Could not look for unresolved issues in " + version.getName() + ": " + e.getMessage());
                return;
            }
            throw new MojoFailureException("Could not look for unresolved issues in " + version.getName() + ": "
                    + e.getMessage(), e);
        }
        List<Issue> issues = found.issues();
        if ( issues.isEmpty() ) {
            getLog().info("Version " + version.getName() + " has no unresolved issues.");
            return;
        }
        String keys = issues.stream().map(Issue::getKey).collect(Collectors.joining(", "))
                + ( found.truncated() ? " and more" : "" );
        String summary = version.getName() + " has " + ( found.truncated() ? "more than " : "" ) + issues.size()
                + " unresolved issue(s): " + keys;

        switch ( mode ) {
        case WARN:
            getLog().warn(summary + ". Releasing anyway; set unresolvedIssues to fail or move to change this.");
            return;
        case FAIL:
            throw new MojoFailureException(summary + ". Resolve or move them, or set unresolvedIssues to warn or move.");
        default:
            if ( found.truncated() ) {
                throw new MojoFailureException(summary + ". Too many to move (at most " + MAX_UNRESOLVED
                        + "); nothing was changed.");
            }
            Version target = moveTarget(versions, version);
            for ( Issue issue : issues ) {
                moveIssue(restClient, issue, version, target);
            }
            getLog().info("Moved " + issues.size() + " unresolved issue(s) from " + version.getName() + " to "
                    + target.getName() + ": " + keys);
        }
    }

    /** The version unresolved issues move to: {@link #moveUnresolvedTo}, or the next unreleased version. */
    private Version moveTarget(Iterable<Version> versions, Version released) throws MojoFailureException {
        if ( moveUnresolvedTo != null && !moveUnresolvedTo.trim().isEmpty() ) {
            Version target = findVersion(versions, moveUnresolvedTo.trim());
            if ( target == null ) {
                throw new MojoFailureException("Version '" + moveUnresolvedTo.trim() + "' (moveUnresolvedTo) not found "
                        + "in Jira; nothing was changed.");
            }
            if ( target.isReleased() || target.getId().equals(released.getId()) ) {
                throw new MojoFailureException("Cannot move unresolved issues to '" + target.getName() + "': it is "
                        + ( target.isReleased() ? "already released" : "the version being released" )
                        + "; nothing was changed.");
            }
            return target;
        }
        boolean after = false;
        for ( Version version : versions ) {
            if ( after && !version.isReleased() && !version.isArchived() ) {
                return version;
            }
            after = after || version.getId().equals(released.getId());
        }
        throw new MojoFailureException("Cannot move unresolved issues: there is no unreleased version after "
                + released.getName() + ". Create one, or set moveUnresolvedTo; nothing was changed.");
    }

    /** Replaces the released version with the target in the issue's fix versions, keeping the others. */
    private void moveIssue(JiraRestClient restClient, Issue issue, Version from, Version to) {
        List<ComplexIssueInputFieldValue> fixVersions = new ArrayList<>();
        if ( issue.getFixVersions() != null ) {
            for ( Version version : issue.getFixVersions() ) {
                if ( !version.getId().equals(from.getId()) && !version.getId().equals(to.getId()) ) {
                    fixVersions.add(ComplexIssueInputFieldValue.with("id", String.valueOf(version.getId())));
                }
            }
        }
        fixVersions.add(ComplexIssueInputFieldValue.with("id", String.valueOf(to.getId())));
        restClient.getIssueClient().updateIssue(issue.getKey(),
                IssueInput.createWithFields(new FieldInput(IssueFieldId.FIX_VERSIONS_FIELD, fixVersions))).claim();
    }

    /**
     * Finds a version by name, ignoring case.
     */
    private Version findVersion(Iterable<Version> versions, String versionName) {
        if ( versions != null ) {
            for ( Version version : versions ) {
                if ( version.getName().equalsIgnoreCase(versionName) ) {
                    return version;
                }
            }
        }

        return null;
    }

    /**
     * 
     * @param restClient
     * @return
     */
    private Iterable<Version> getProjectVersions(JiraRestClient restClient) {
        return restClient.getProjectClient().getProject(getJiraProjectKey()).claim().getVersions();
    }

    /**
     * Returns the latest unreleased version
     * 
     * @param versions
     * @return
     */
    public Version calculateLatestReleaseVersion(Iterable<Version> versions) {
        for ( Version version : versions ) {
            if ( ! version.isReleased() ) {
                return version;
            }
        }

        return null;
    }

    /**
     * 
     * @param restClient
     * @param releaseVersion
     * @return 
     */
    private Version markVersionAsReleased(JiraRestClient restClient, Version releaseVersion) {
        VersionInputBuilder vib = new VersionInputBuilder(getJiraProjectKey(), releaseVersion);
        
        vib.setReleased(true);
        vib.setReleaseDate(LocalDate.now());

        Version updatedVersion = restClient.getVersionRestClient().updateVersion(releaseVersion.getSelf(), vib.build()).claim();

        getLog().info("Version " + updatedVersion.getName() + " was released in JIRA.");
        
        return updatedVersion;
    }

    /**
     * @return the releaseVersion
     */
    public String getReleaseVersion() {
        return releaseVersion;
    }

    /**
     * @param releaseVersion the releaseVersion to set
     */
    public void setReleaseVersion(String releaseVersion) {
        this.releaseVersion = releaseVersion;
    }

    /**
     * @return the autoDiscoverLatestRelease
     */
    public boolean isAutoDiscoverLatestRelease() {
        return autoDiscoverLatestRelease;
    }

    /**
     * @param autoDiscoverLatestRelease the autoDiscoverLatestRelease to set
     */
    public void setAutoDiscoverLatestRelease(boolean autoDiscoverLatestRelease) {
        this.autoDiscoverLatestRelease = autoDiscoverLatestRelease;
    }

    public String getUnresolvedIssues() {
        return unresolvedIssues;
    }

    public void setUnresolvedIssues(String unresolvedIssues) {
        this.unresolvedIssues = unresolvedIssues;
    }

    public String getMoveUnresolvedTo() {
        return moveUnresolvedTo;
    }

    public void setMoveUnresolvedTo(String moveUnresolvedTo) {
        this.moveUnresolvedTo = moveUnresolvedTo;
    }
}

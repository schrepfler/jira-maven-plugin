package net.sigmalab.maven.plugin.jira;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import net.sigmalab.maven.plugin.jira.client.JiraClient;
import net.sigmalab.maven.plugin.jira.client.JiraException;
import net.sigmalab.maven.plugin.jira.client.JiraIssue;
import net.sigmalab.maven.plugin.jira.client.JiraVersion;
import net.sigmalab.maven.plugin.jira.client.ReleaseReadiness;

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
     * The version to release (a -SNAPSHOT suffix is dropped). A version that is already released is left as it is.
     */
    @Parameter(defaultValue = "${project.version}")
    private String releaseVersion;

    /**
     * Releases the first version, in the project's version order, that is neither released nor archived, instead
     * of the one named by releaseVersion.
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
     * <li>{@code remove}: take the version off their fix versions (keeping any others), then release;</li>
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
        WARN, FAIL, MOVE, REMOVE, IGNORE
    }

    /**
     * What to do when Jira Cloud holds the release back, for example because the version needs approvals that are
     * not given yet. Releasing in Jira means different things to different teams: for some it is the build and tag,
     * for others the deployment, with sign-off. When Jira says the version cannot be released yet, its owners have
     * decided that, so the plugin does not release it over their heads:
     * <ul>
     * <li>{@code wait} (default): leave the version unreleased, with a warning, and let the build go on (it may have
     * deployed artifacts already). Release it in Jira once it is approved;</li>
     * <li>{@code fail}: fail the build and leave the version unreleased;</li>
     * <li>{@code ignore}: do not ask Jira, and release as before.</li>
     * </ul>
     * Jira Cloud only; on Jira Server and Data Center there is nothing to ask. If Jira Cloud cannot be asked, the
     * build warns and releases as before.
     */
    @Parameter(property = "jira.release.pendingApprovals", defaultValue = "wait")
    private String pendingApprovals = "wait";

    private enum ApprovalMode {
        WAIT, FAIL, IGNORE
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
        approvalMode();
    }

    private ApprovalMode approvalMode() throws MojoFailureException {
        String mode = pendingApprovals == null || pendingApprovals.trim().isEmpty() ? "wait" : pendingApprovals.trim();
        try {
            return ApprovalMode.valueOf(mode.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new MojoFailureException("Unknown pendingApprovals '" + mode + "'. Use wait, fail or ignore.");
        }
    }

    /**
     * Asks Jira Cloud whether the version can be released now.
     *
     * @return false when the version must stay unreleased
     */
    private boolean readyInJira(JiraClient client, JiraVersion version) throws MojoFailureException {
        ApprovalMode mode = approvalMode();
        if ( mode == ApprovalMode.IGNORE || isJiraServerDeployment() ) {
            return true;
        }
        Optional<ReleaseReadiness> answer;
        try {
            answer = client.releaseReadiness(version);
        } catch (JiraException e) {
            if ( isJiraCloud() ) {
                getLog().warn("Could not ask Jira Cloud whether " + version.name() + " can be released ("
                        + e.getMessage() + "); releasing it. Set pendingApprovals to ignore to skip this check.");
            } else {
                // A Jira URL not known to be Cloud: most likely Jira Server or Data Center, which has no approvals.
                getLog().debug("No Jira Cloud release approvals for " + version.name() + ": " + e.getMessage());
            }
            return true;
        }
        if ( answer.isEmpty() ) {
            return true;
        }
        ReleaseReadiness readiness = answer.get();
        if ( !readiness.stages().isEmpty() ) {
            getLog().info("Version " + version.name() + " is in release stage "
                    + ( readiness.currentStage() != null ? "'" + readiness.currentStage() + "'" : "(unknown)" )
                    + " of " + String.join(", ", readiness.stages()) + "; releasing moves it to Released.");
        }
        if ( readiness.canRelease() ) {
            return true;
        }
        String why = "Jira holds back the release of " + version.name()
                + ( readiness.blockedReason() != null && !readiness.blockedReason().isBlank()
                        ? ": " + readiness.blockedReason()
                        : readiness.approvalsRequired() && !readiness.hasApproval() ? ": it needs approval first"
                                : "" );
        if ( mode == ApprovalMode.FAIL ) {
            throw new MojoFailureException(why + ". The version stays unreleased; release it in Jira once it is "
                    + "approved, or set pendingApprovals to wait.");
        }
        getLog().warn(why + ". The version stays unreleased; release it in Jira once it is approved. Set "
                + "pendingApprovals to fail to stop the build instead.");
        return false;
    }

    private UnresolvedMode unresolvedMode() throws MojoFailureException {
        String mode = unresolvedIssues == null || unresolvedIssues.trim().isEmpty() ? "warn" : unresolvedIssues.trim();
        try {
            return UnresolvedMode.valueOf(mode.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new MojoFailureException("Unknown unresolvedIssues '" + mode + "'. Use warn, fail, move, remove or ignore.");
        }
    }

    @Override
    public void doExecute(JiraClient client) throws MojoFailureException {
        // Validate mojo-specific parameters
        validateMojoParameters();
        
        Iterable<JiraVersion> versions = getProjectVersions(client);
        String versionName = ( releaseVersion != null ? releaseVersion.replace("-SNAPSHOT", "") : null );
        JiraVersion thisReleaseVersion = ( autoDiscoverLatestRelease ? calculateLatestReleaseVersion(versions)
                                                                 : findVersion(versions, versionName) );

        if ( thisReleaseVersion != null ) {
            if ( thisReleaseVersion.released() ) {
                // Releasing again would overwrite the release date, and could move issues out of a shipped version.
                getLog().info("Version " + thisReleaseVersion.name() + " is already released in JIRA"
                        + ( thisReleaseVersion.releaseDate() != null ? " (" + thisReleaseVersion.releaseDate() + ")" : "" )
                        + ". Nothing to do.");
                return;
            }
            getLog().debug("Releasing Version " + thisReleaseVersion.name());

            // Before anything changes: issues are not moved for a release that does not happen.
            if ( !readyInJira(client, thisReleaseVersion) ) {
                return;
            }
            handleUnresolvedIssues(client, versions, thisReleaseVersion);
            markVersionAsReleased(client, thisReleaseVersion);
        } else {
            if (autoDiscoverLatestRelease) {
                throw new MojoFailureException("No unreleased version found to release. Please create a version first.");
            } else {
                throw new MojoFailureException("Version '" + versionName + "' not found in JIRA. Please check the version exists.");
            }
        }
    }

    /** Warns about, fails on, or moves the version's unresolved issues, according to {@link #unresolvedIssues}. */
    private void handleUnresolvedIssues(JiraClient client, Iterable<JiraVersion> versions, JiraVersion version)
            throws MojoFailureException {
        UnresolvedMode mode = unresolvedMode();
        if ( mode == UnresolvedMode.IGNORE ) {
            return;
        }
        // By id, which is exact; by quoted name only if Jira reported no id ("fixVersion = null" would match
        // issues without any fix version).
        String fixVersion = version.id() != null ? String.valueOf(version.id()) : quote(version.name());
        String jql = "project = " + quote(getJiraProjectKey()) + " AND fixVersion = " + fixVersion
                + " AND resolution IS EMPTY";
        IssueSearch.Found found;
        try {
            found = searchIssues(client, jql, MAX_UNRESOLVED);
        } catch (JiraException | MojoFailureException e) {
            if ( mode == UnresolvedMode.WARN ) {
                getLog().warn("Could not look for unresolved issues in " + version.name() + ": " + e.getMessage());
                return;
            }
            throw new MojoFailureException("Could not look for unresolved issues in " + version.name() + ": "
                    + e.getMessage(), e);
        }
        List<JiraIssue> issues = found.issues();
        if ( issues.isEmpty() ) {
            getLog().info("Version " + version.name() + " has no unresolved issues.");
            return;
        }
        String keys = issues.stream().map(JiraIssue::key).collect(Collectors.joining(", "))
                + ( found.truncated() ? " and more" : "" );
        String summary = version.name() + " has " + ( found.truncated() ? "more than " : "" ) + issues.size()
                + " unresolved issue(s): " + keys;

        switch ( mode ) {
        case WARN:
            getLog().warn(summary + ". Releasing anyway; set unresolvedIssues to fail, move or remove to change this.");
            return;
        case REMOVE:
            if ( found.truncated() ) {
                throw new MojoFailureException(summary + ". Too many to change (at most " + MAX_UNRESOLVED
                        + "); nothing was changed.");
            }
            for ( JiraIssue issue : issues ) {
                client.setFixVersions(issue.key(), otherFixVersions(issue, version, null));
            }
            getLog().info("Removed " + version.name() + " from the fix versions of " + issues.size()
                    + " unresolved issue(s): " + keys);
            return;
        case FAIL:
            throw new MojoFailureException(summary + ". Resolve or move them, or set unresolvedIssues to warn, move or "
                    + "remove.");
        default:
            if ( found.truncated() ) {
                throw new MojoFailureException(summary + ". Too many to move (at most " + MAX_UNRESOLVED
                        + "); nothing was changed.");
            }
            JiraVersion target = moveTarget(versions, version);
            if ( target.id() == null ) {
                throw new MojoFailureException("Cannot move unresolved issues to '" + target.name()
                        + "': Jira reported no id for it; nothing was changed.");
            }
            for ( JiraIssue issue : issues ) {
                moveIssue(client, issue, version, target);
            }
            getLog().info("Moved " + issues.size() + " unresolved issue(s) from " + version.name() + " to "
                    + target.name() + ": " + keys);
        }
    }

    /** The version unresolved issues move to: {@link #moveUnresolvedTo}, or the next unreleased version. */
    private JiraVersion moveTarget(Iterable<JiraVersion> versions, JiraVersion released) throws MojoFailureException {
        if ( moveUnresolvedTo != null && !moveUnresolvedTo.trim().isEmpty() ) {
            JiraVersion target = findVersion(versions, moveUnresolvedTo.trim());
            if ( target == null ) {
                throw new MojoFailureException("Version '" + moveUnresolvedTo.trim() + "' (moveUnresolvedTo) not found "
                        + "in Jira; nothing was changed.");
            }
            if ( target.released() || Objects.equals(target.id(), released.id()) ) {
                throw new MojoFailureException("Cannot move unresolved issues to '" + target.name() + "': it is "
                        + ( target.released() ? "already released" : "the version being released" )
                        + "; nothing was changed.");
            }
            return target;
        }
        boolean after = false;
        for ( JiraVersion version : versions ) {
            if ( after && !version.released() && !version.archived() ) {
                return version;
            }
            after = after || Objects.equals(version.id(), released.id());
        }
        throw new MojoFailureException("Cannot move unresolved issues: there is no unreleased version after "
                + released.name() + ". Create one, or set moveUnresolvedTo; nothing was changed.");
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Replaces the released version with the target in the issue's fix versions, keeping the others. */
    private void moveIssue(JiraClient client, JiraIssue issue, JiraVersion from, JiraVersion to) {
        List<Long> fixVersions = otherFixVersions(issue, from, to);
        fixVersions.add(to.id());
        client.setFixVersions(issue.key(), fixVersions);
    }

    /** The issue's fix versions other than these two (either may be null). */
    private static List<Long> otherFixVersions(JiraIssue issue, JiraVersion from, JiraVersion to) {
        List<Long> fixVersions = new ArrayList<>();
        for ( JiraVersion version : issue.fixVersions() ) {
            if ( version.id() != null && !Objects.equals(version.id(), from.id())
                    && ( to == null || !Objects.equals(version.id(), to.id()) ) ) {
                fixVersions.add(version.id());
            }
        }
        return fixVersions;
    }

    /**
     * Finds a version by name, ignoring case.
     */
    private JiraVersion findVersion(Iterable<JiraVersion> versions, String versionName) {
        if ( versions != null ) {
            for ( JiraVersion version : versions ) {
                if ( version.name().equalsIgnoreCase(versionName) ) {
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
    private Iterable<JiraVersion> getProjectVersions(JiraClient client) {
        return client.versions(getJiraProjectKey());
    }

    /**
     * The version autoDiscoverLatestRelease releases: the first one in the project's order that is neither released
     * nor archived.
     *
     * @return the version, or null when there is none
     */
    public JiraVersion calculateLatestReleaseVersion(Iterable<JiraVersion> versions) {
        for ( JiraVersion version : versions ) {
            if ( !version.released() && !version.archived() ) {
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
    private JiraVersion markVersionAsReleased(JiraClient client, JiraVersion releaseVersion) {
        JiraVersion updatedVersion = client.releaseVersion(getJiraProjectKey(), releaseVersion, LocalDate.now());

        getLog().info("Version " + updatedVersion.name() + " was released in JIRA.");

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

    public String getPendingApprovals() {
        return pendingApprovals;
    }

    public void setPendingApprovals(String pendingApprovals) {
        this.pendingApprovals = pendingApprovals;
    }

    public String getMoveUnresolvedTo() {
        return moveUnresolvedTo;
    }

    public void setMoveUnresolvedTo(String moveUnresolvedTo) {
        this.moveUnresolvedTo = moveUnresolvedTo;
    }
}

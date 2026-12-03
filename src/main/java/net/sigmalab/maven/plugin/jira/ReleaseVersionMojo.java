package net.sigmalab.maven.plugin.jira;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.joda.time.DateTime;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.domain.Version;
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

            markVersionAsReleased(jiraRestClient, thisReleaseVersion);
        } else {
            if (autoDiscoverLatestRelease) {
                throw new MojoFailureException("No unreleased version found to release. Please create a version first.");
            } else {
                throw new MojoFailureException("Version '" + versionName + "' not found in JIRA. Please check the version exists.");
            }
        }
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
        vib.setReleaseDate(new DateTime());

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
}

package net.sigmalab.maven.plugin.jira;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import net.sigmalab.maven.plugin.jira.client.JiraClient;
import net.sigmalab.maven.plugin.jira.client.JiraException;
import net.sigmalab.maven.plugin.jira.client.JiraVersion;

/**
 * Goal that creates a version in a JIRA project. NOTE: REST API access must be
 * enabled in your JIRA installation. Check JIRA docs for more info.
 * 
 * @author George Gastaldi
 * @author Srdan Srepfler
 * @author dgrierso
 */
@Mojo(name = "create-new-jira-version", defaultPhase = LifecyclePhase.DEPLOY)
public class CreateNewVersionMojo extends AbstractJiraMojo {

    /**
     * Next Development Version
     */
    @Parameter(defaultValue = "${project.version}", required = true)
    private String developmentVersion;

    /**
     * Final name of the build artifact
     */
    @Parameter(defaultValue = "${project.build.finalName}")
    private String finalName;

    /**
     * Whether the final name is to be used for the version; defaults to false.
     */
    @Parameter
    private boolean finalNameUsedForVersion;

    /**
     * Description for the version
     */
    @Parameter(defaultValue = "${project.name}")
    private String versionDescription;

    /**
     * Start date of the new version, shown on Jira's Releases page: {@code today} (the default) for the day of the
     * build, a date as {@code yyyy-MM-dd}, or {@code none} to leave it empty. An existing version is not changed. If
     * Jira refuses the start date, the version is created without one, with a warning.
     * <p>
     * On the command line: {@code -Djira.versionStartDate=none}.
     */
    @Parameter(property = "jira.versionStartDate", defaultValue = "today")
    private String versionStartDate = "today";

    /**
     * Validates the specific parameters for this mojo
     * 
     * @throws MojoFailureException if validation fails
     */
    private void validateMojoParameters() throws MojoFailureException {
        // Validate developmentVersion
        if (developmentVersion == null || developmentVersion.trim().isEmpty()) {
            throw new MojoFailureException("Development version is required. Please set developmentVersion parameter.");
        }
        
        // If finalNameUsedForVersion is true, validate finalName
        if (finalNameUsedForVersion && (finalName == null || finalName.trim().isEmpty())) {
            throw new MojoFailureException("Final name is required when finalNameUsedForVersion is true. Please set finalName parameter.");
        }

        startDate();
    }

    /** The parsed {@link #versionStartDate}, or null when it is not set. */
    private LocalDate startDate() throws MojoFailureException {
        if ( versionStartDate == null || versionStartDate.trim().isEmpty()
                || "none".equalsIgnoreCase(versionStartDate.trim()) ) {
            return null;
        }
        String value = versionStartDate.trim();
        if ( "today".equalsIgnoreCase(value) ) {
            return LocalDate.now();
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new MojoFailureException("versionStartDate must be today, none or a date as yyyy-MM-dd, not ["
                    + value + "].");
        }
    }

    @Override
    public void doExecute(JiraClient client) throws MojoFailureException {
        // Validate mojo-specific parameters
        validateMojoParameters();
        
        String newVersionName = computeVersionName();
        getLog().debug(String.format("Name of version to be created == [%s]", newVersionName));

        Iterable<JiraVersion> projectVersions = client.versions(getJiraProjectKey());

        if ( versionAlreadyExists(projectVersions, newVersionName) ) {
            getLog().warn(String.format("Version %s already exists in %s. Nothing to do.", newVersionName, getSettingsKey()));
            return;
        }

        getLog().debug(String.format("New version description: [%s]", versionDescription));

        JiraVersion created = createVersion(client, newVersionName, startDate());
        getLog().info(String.format("Version created in %s for project key [%s] : %s", getSettingsKey(), getJiraProjectKey(), created.name()));
    }

    /** Creates the version, without the start date if Jira refuses it (older Jira, or a field it rejects). */
    private JiraVersion createVersion(JiraClient client, String name, LocalDate startDate) {
        try {
            return client.createVersion(getJiraProjectKey(), name, versionDescription, startDate);
        } catch (JiraException e) {
            if ( startDate == null || e.status().orElse(0) != 400 ) {
                throw e;
            }
            getLog().warn("Jira refused version " + name + " with a start date (" + e.getMessage() + "); creating it "
                    + "without one. Set versionStartDate to none to skip the start date.");
            return client.createVersion(getJiraProjectKey(), name, versionDescription, null);
        }
    }

    /**
     * Check if version is already present on array
     * 
     * @param remoteVersions
     * @param newDevVersion
     * @return
     */
    private boolean versionAlreadyExists(Iterable<JiraVersion> remoteVersions, String newDevVersion) {
        if ( remoteVersions != null ) {
            for ( JiraVersion remoteVersion : remoteVersions ) {
                if ( remoteVersion.name().equalsIgnoreCase(newDevVersion) ) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Compute the name of the version to be created based upon the settings
     * provided.
     * 
     * @return
     */
    private String computeVersionName() {
        String name = ( isFinalNameUsedForVersion() ? finalName : developmentVersion );

        // Remove the -SNAPSHOT suffix from the version name
        name = name.replace("-SNAPSHOT", "");

        return name;
    }

    public String getDevelopmentVersion() {
        return developmentVersion;
    }

    public void setDevelopmentVersion(String developmentVersion) {
        this.developmentVersion = developmentVersion;
    }

    public String getFinalName() {
        return finalName;
    }

    public void setFinalName(String finalName) {
        this.finalName = finalName;
    }

    public String getVersionDescription() {
        return versionDescription;
    }

    public void setVersionDescription(String versionDescription) {
        this.versionDescription = versionDescription;
    }

    public String getVersionStartDate() {
        return versionStartDate;
    }

    public void setVersionStartDate(String versionStartDate) {
        this.versionStartDate = versionStartDate;
    }

    /**
     * @return the finalNameUsedForVersion
     */
    public boolean isFinalNameUsedForVersion() {
        return finalNameUsedForVersion;
    }

    /**
     * @param finalNameUsedForVersion the finalNameUsedForVersion to set
     */
    public void setFinalNameUsedForVersion(boolean finalNameUsedForVersion) {
        this.finalNameUsedForVersion = finalNameUsedForVersion;
    }
}

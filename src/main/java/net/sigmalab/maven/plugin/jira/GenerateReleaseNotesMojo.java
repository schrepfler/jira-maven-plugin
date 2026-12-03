package net.sigmalab.maven.plugin.jira;

import static java.text.MessageFormat.format;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.SearchResult;

import net.sigmalab.maven.plugin.jira.formats.Generator;

/**
 * Goal that generates release notes based on a version in a JIRA project.
 * 
 * @author George Gastaldi
 * @author dgrierso
 */
@Mojo(name = "generate-release-notes", defaultPhase = LifecyclePhase.DEPLOY)
public class GenerateReleaseNotesMojo extends AbstractJiraMojo {

    /** Issues requested per search call; Jira may return fewer per page than asked for. */
    static final int PAGE_SIZE = 100;

    /**
     * JQL Template to find issues associated with this version.
     * 
     * Parameter 0 = Project Key
     * Parameter 1 = Fix version
     */
    @Parameter(defaultValue = "project = ''{0}'' AND fixVersion = ''{1}''", required = true)
    String jqlTemplate;

    /**
     * Max number of issues to return
     */
    @Parameter(defaultValue = "500", required = true)
    int maxIssues = 500;  // Default matches @parameter annotation

    /**
     * Released Version
     */
    @Parameter(defaultValue = "${project.version}")
    String releaseVersion;

    /**
     * Target file. Defaults to {@code releaseNotes.<ext>} in the build directory, with the extension
     * matching the format: {@code .txt}, {@code .md} or {@code .html} ({@code .txt} for custom formats).
     */
    @Parameter
    File targetFile;

    /**
     * Directory for the default target file.
     */
    @Parameter(defaultValue = "${project.build.directory}", readonly = true)
    File outputDirectory;

    /**
     * Text to be appended BEFORE all issues details.
     */
    @Parameter
    String beforeText;

    /**
     * Text to be appended AFTER all issues details.
     */
    @Parameter
    String afterText;

    /**
     * Format of the generated release note.
     * 
     * Options are: PlainTextGenerator | MarkDownGenerator | HtmlGenerator
     */
    @Parameter(defaultValue = "PlainTextGenerator")
    String format;

    /**
     * Validates the specific parameters for this mojo
     * 
     * @throws MojoFailureException if validation fails
     */
    private void validateMojoParameters() throws MojoFailureException {
        // Validate releaseVersion
        if (releaseVersion == null || releaseVersion.trim().isEmpty()) {
            throw new MojoFailureException("Release version is required. Please set releaseVersion parameter.");
        }
        
        // Validate jqlTemplate
        if (jqlTemplate == null || jqlTemplate.trim().isEmpty()) {
            throw new MojoFailureException("JQL template is required. Please set jqlTemplate parameter.");
        }
        
        // Validate maxIssues
        if (maxIssues <= 0) {
            throw new MojoFailureException("Maximum number of issues must be greater than zero. Please set a valid maxIssues parameter.");
        }
        
        // Validate format
        if (format == null || format.trim().isEmpty()) {
            throw new MojoFailureException("Format is required. Please set format parameter.");
        }

        // Validate targetFile, defaulting it from the build directory and the format
        if (targetFile == null) {
            if (outputDirectory == null) {
                throw new MojoFailureException("Target file is required. Please set targetFile parameter.");
            }
            targetFile = new File(outputDirectory, "releaseNotes." + defaultExtension(format));
        }
    }

    static String defaultExtension(String format) {
        switch ( format ) {
            case "MarkDownGenerator": return "md";
            case "HtmlGenerator":     return "html";
            default:                  return "txt";
        }
    }

    @Override
    public void doExecute(JiraRestClient jiraRestClient) throws MojoFailureException {
        // Validate mojo-specific parameters
        validateMojoParameters();
        
        getLog().info("Generating release note ...");
        
        List<Issue> issues = getIssues(jiraRestClient);
        getLog().info("Found " + issues.size() + " issues.");

        try {
            output(jiraRestClient, issues);
        }
        catch ( IOException e ) {
            throw new MojoFailureException("Unable to generate release notes", e);
        }
    }

    /**
     * Recover issues from JIRA based on JQL Filter, page by page, up to {@link #maxIssues}.
     * 
     * @param restClient
     * @return
     */
    private List<Issue> getIssues(JiraRestClient restClient) {
        String version = releaseVersion.replace("-SNAPSHOT", "");
        String jql = format(jqlTemplate, getJiraProjectKey(), version);
        getLog().info("Searching for issues matching JQL Query: " + jql);

        List<Issue> issues = new ArrayList<>();
        int total = 0;
        while ( issues.size() < maxIssues ) {
            int pageSize = Math.min(PAGE_SIZE, maxIssues - issues.size());
            SearchResult page = restClient.getSearchClient().searchJql(jql, pageSize, issues.size(), null).claim();
            total = page.getTotal();

            int received = 0;
            for ( Issue issue : page.getIssues() ) {
                if ( issues.size() >= maxIssues ) {
                    break;
                }
                issues.add(issue);
                received++;
            }

            if ( received == 0 || issues.size() >= total ) {
                break;
            }
        }

        if ( total > issues.size() ) {
            getLog().warn("The search matched " + total + " issues; only the first " + issues.size()
                    + " are in the release notes. Raise maxIssues to include more.");
        }
        return issues;
    }

    /**
     * Writes issues to output
     * 
     * @param restClient
     * @param issues
     * @throws IOException
     */
    private void output(JiraRestClient restClient, Iterable<Issue> issues) throws IOException {
        getLog().info("Release notes will be found in: " + targetFile);

        if ( issues == null ) {
            getLog().warn("No Jira issues found.");
        }

        validateOutputFile(targetFile);
        File parent = targetFile.getAbsoluteFile().getParentFile();
        if ( parent != null && !parent.isDirectory() && !parent.mkdirs() ) {
            throw new IOException("Could not create directory " + parent);
        }
        
        try ( OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(targetFile, false), "UTF8");
                PrintWriter ps = new PrintWriter(writer) ) {

            Generator generator = null;
            try {
                // If the format has been specified using a custom class (i.e. has dots from the package name) 
                // then don't prepend our default package location onto the name of the class to be loaded.
                String formatPackage = ( format.contains(".") ? "" : "net.sigmalab.maven.plugin.jira.formats" );
                
                Class<?> clazz = Class.forName(formatPackage + "." + format);
                Constructor<?> constructor = clazz.getConstructor(JiraRestClient.class, Iterable.class, String.class, 
                                                                  String.class, String.class);
                generator = (Generator) constructor.newInstance(restClient, issues, this.getJiraURL(), beforeText, afterText);
                
                getLog().info("Using " + format + " format for release notes.");
            }
            catch ( ClassNotFoundException | NoSuchMethodException e ) {
                String msg = "Could not find class [" + format + "] to generate the release note.";
                getLog().error(msg);
                throw new IOException(msg, e);
            }
            catch ( InstantiationException | IllegalAccessException | IllegalArgumentException
                    | InvocationTargetException e ) {
                String msg = "Could not instantiate an instance of [" + format + "].";
                getLog().error(msg);
                throw new IOException(msg, e);
            }

            // We must have a generator object by this point otherwise we can go
            // no further, so double check and throw an exception if necessary.
            if ( generator == null ) {
                String msg = "No release note generator object created - exiting!";
                getLog().error(msg);
                throw new IOException(msg);
            }

            generator.output(ps);
            getLog().info("Release notes generated.");
        }
    }

    private void validateOutputFile(File f) throws IOException {
        // Creates a new file - DOES NOT APPEND - so warn if the file already exists.
        if ( f.exists() && ! f.isDirectory() ) { 
            getLog().warn("Target release notes file already exists - this will be overwritten!");
        }
        else if ( f.isDirectory() ) {
            String errorString = "Target release note filename already exists and is a directory";
            getLog().error(errorString + " - exiting!");
            
            throw new IOException(errorString);
        }
    }

    public String getJqlTemplate() {
        return jqlTemplate;
    }

    public void setJqlTemplate(String jqlTemplate) {
        this.jqlTemplate = jqlTemplate;
    }

    public int getMaxIssues() {
        return maxIssues;
    }

    public void setMaxIssues(int maxIssues) {
        this.maxIssues = maxIssues;
    }

    public String getReleaseVersion() {
        return releaseVersion;
    }

    public void setReleaseVersion(String releaseVersion) {
        this.releaseVersion = releaseVersion;
    }

    public File getTargetFile() {
        return targetFile;
    }

    public void setTargetFile(File targetFile) {
        this.targetFile = targetFile;
    }

    public String getBeforeText() {
        return beforeText;
    }

    public void setBeforeText(String beforeText) {
        this.beforeText = beforeText;
    }

    public String getAfterText() {
        return afterText;
    }

    public void setAfterText(String afterText) {
        this.afterText = afterText;
    }

    public String getFormat() {
        return format;
    }
    
    public void setOutputDirectory(File outputDirectory) {
        this.outputDirectory = outputDirectory;
    }

    public void setFormat(String format) {
        this.format = format;
        
    }
}

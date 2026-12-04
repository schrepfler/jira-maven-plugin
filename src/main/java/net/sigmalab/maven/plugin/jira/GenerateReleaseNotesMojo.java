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
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.RestClientException;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.SearchResult;

import net.sigmalab.maven.plugin.jira.commits.CommitHistory;
import net.sigmalab.maven.plugin.jira.commits.CommitReport;
import net.sigmalab.maven.plugin.jira.commits.GitException;
import net.sigmalab.maven.plugin.jira.formats.Generator;
import net.sigmalab.maven.plugin.jira.formats.IssueColumns;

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
     * Fields requested from Jira Cloud's /search/jql, which returns only issue ids unless fields are named.
     * The classic search returns the navigable fields by default.
     */
    static final Set<String> CLOUD_SEARCH_FIELDS = Collections.singleton("*navigable");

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
     * The issue fields shown for each issue by the built-in formats, in order. Built-in columns: key,
     * summary, type, status, priority, resolution, assignee, reporter, components, labels, fixVersions,
     * created, updated, due; any custom field by id, such as customfield_10010. Defaults to key, summary.
     * <p>
     * On the command line: {@code -Djira.releaseNotes.columns=key,type,summary}.
     */
    @Parameter(property = "jira.releaseNotes.columns")
    List<String> columns;

    /**
     * Groups issues into one section per value of this column, such as {@code type} for Bugs, Stories,
     * Tasks... Sections appear in the order their first issue is found. Any column name may be used;
     * not set (or {@code none}) means no grouping.
     */
    @Parameter(property = "jira.releaseNotes.groupBy")
    String groupBy;

    /**
     * Adds the release's conventional commits (https://www.conventionalcommits.org), read with the git command
     * line, after the issues: Breaking changes, then one section per commitSections entry, then the gaps
     * between Jira and git. Git problems (no git, not a repository...) only produce a warning.
     */
    @Parameter(property = "jira.releaseNotes.commits", defaultValue = "false")
    boolean commits;

    /** Start of the commit range (a tag, branch or commit); by default the previous release tag. */
    @Parameter(property = "jira.releaseNotes.commitsSince")
    String commitsSince;

    /** Which tags are release tags, as a git describe --match glob, when finding the previous release. */
    @Parameter(property = "jira.releaseNotes.commitTagPattern", defaultValue = "v*")
    String commitTagPattern = "v*";

    /**
     * Commit type to section title, in order, as type=Title entries. Defaults to feat=Features, fix=Fixes,
     * perf=Performance. Breaking commits of any type always come first, under Breaking changes.
     */
    @Parameter(property = "jira.releaseNotes.commitSections")
    List<String> commitSections;

    /** The project directory, whose git history is read. */
    @Parameter(defaultValue = "${project.basedir}", readonly = true)
    File basedir;

    /** The project's SCM URL, used to link commits on GitHub and GitLab. */
    @Parameter(defaultValue = "${project.scm.url}", readonly = true)
    String scmUrl;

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

        // Validate columns and groupBy, so a typo fails before Jira is contacted
        try {
            IssueColumns.parse(columns);
            if ( groupBy != null && !groupBy.trim().isEmpty() && !"none".equalsIgnoreCase(groupBy.trim()) ) {
                IssueColumns.parse(java.util.Collections.singletonList(groupBy));
            }
        } catch (IllegalArgumentException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }

        if ( commits ) {
            if ( commitTagPattern == null || commitTagPattern.trim().isEmpty() ) {
                throw new MojoFailureException("commitTagPattern must not be empty, for example v*.");
            }
            try {
                CommitReport.parseSections(commitSections);
            } catch (IllegalArgumentException e) {
                throw new MojoFailureException(e.getMessage(), e);
            }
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
        commitReport = commits ? readCommits(issues) : null;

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
    private List<Issue> getIssues(JiraRestClient restClient) throws MojoFailureException {
        String version = releaseVersion.replace("-SNAPSHOT", "");
        String jql = format(jqlTemplate, getJiraProjectKey(), version);
        getLog().info("Searching for issues matching JQL Query: " + jql);

        if ( isJiraCloud() ) {
            return searchCloud(restClient, jql);
        }
        try {
            return searchServer(restClient, jql);
        } catch (RestClientException e) {
            if ( isRemovedSearchApi(e) ) {
                throw new MojoFailureException("Jira rejected the classic search API, which Jira Cloud has removed. "
                        + "If " + getJiraURL() + " is a Jira Cloud site, set <jiraDeployment>cloud</jiraDeployment> "
                        + "(or -Djira.deployment=cloud).", e);
            }
            throw e;
        }
    }

    /** Jira Server / Data Center: /search, paged with startAt. */
    private List<Issue> searchServer(JiraRestClient restClient, String jql) {
        List<Issue> issues = new ArrayList<>();
        int total = 0;
        while ( issues.size() < maxIssues ) {
            int pageSize = Math.min(PAGE_SIZE, maxIssues - issues.size());
            SearchResult page = restClient.getSearchClient().searchJql(jql, pageSize, issues.size(), null).claim();
            total = page.getTotal();

            int received = addUpToMax(issues, page);
            if ( received == 0 || issues.size() >= total ) {
                break;
            }
        }

        if ( total > issues.size() ) {
            warnTruncated(String.valueOf(total), issues.size());
        }
        return issues;
    }

    /** Jira Cloud: /search/jql, paged with nextPageToken; the total is not reported. */
    private List<Issue> searchCloud(JiraRestClient restClient, String jql) {
        List<Issue> issues = new ArrayList<>();
        String nextPageToken = null;
        do {
            int pageSize = Math.min(PAGE_SIZE, maxIssues - issues.size());
            SearchResult page = restClient.getSearchClient()
                    .enhancedSearchJql(jql, pageSize, nextPageToken, CLOUD_SEARCH_FIELDS, null).claim();
            int received = addUpToMax(issues, page);
            nextPageToken = page.getNextPageToken();
            if ( received == 0 ) {
                break;
            }
        } while ( nextPageToken != null && issues.size() < maxIssues );

        if ( nextPageToken != null ) {
            warnTruncated("more than " + issues.size(), issues.size());
        }
        return issues;
    }

    private int addUpToMax(List<Issue> issues, SearchResult page) {
        int received = 0;
        for ( Issue issue : page.getIssues() ) {
            if ( issues.size() >= maxIssues ) {
                break;
            }
            issues.add(issue);
            received++;
        }
        return received;
    }

    private void warnTruncated(String matched, int included) {
        getLog().warn("The search matched " + matched + " issues; only the first " + included
                + " are in the release notes. Raise maxIssues to include more.");
    }

    /** Jira Cloud answers the removed classic search with 410 Gone, or an error pointing at /search/jql. */
    private static boolean isRemovedSearchApi(RestClientException e) {
        boolean gone = e.getStatusCode().isPresent() && e.getStatusCode().get() == 410;
        String message = String.valueOf(e.getMessage());
        return gone || message.contains("search/jql") || message.contains("has been removed");
    }

    private CommitReport commitReport;

    /** The release's commits from git, or null (with a warning) when git cannot provide them. */
    private CommitReport readCommits(List<Issue> issues) {
        File directory = basedir != null ? basedir : new File(".");
        try {
            CommitHistory history = CommitHistory.in(directory);
            if ( history.isShallow() ) {
                getLog().warn("The git repository is a shallow clone, so the previous release tag and older commits may "
                        + "be missing. Fetch the full history, for example actions/checkout with fetch-depth: 0.");
            }
            String since = commitsSince != null && !commitsSince.trim().isEmpty() ? commitsSince.trim()
                    : history.previousTag(commitTagPattern.trim()).orElse(null);
            CommitReport report = CommitReport.of(history.commits(since), getJiraProjectKey(),
                    issues.stream().map(Issue::getKey).collect(java.util.stream.Collectors.toList()),
                    CommitReport.parseSections(commitSections), scmUrl);
            getLog().info("Commits " + (since != null ? "since " + since : "in the whole history") + ": " + report.read()
                    + " read, " + report.shown() + " shown, " + (report.read() - report.shown())
                    + " not shown (not conventional, or a type without a section).");
            if ( report.hasGaps() ) {
                getLog().info(report.issuesWithoutCommit().size() + " issue(s) without a commit, "
                        + report.commitsWithoutIssue().size() + " commit(s) without an issue.");
            }
            return report;
        } catch (GitException e) {
            getLog().warn("Release notes are written without commits: " + e.getMessage());
            return null;
        }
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

            generator.setColumns(columns);
            generator.setCommitReport(commitReport);
            generator.setGroupBy(groupBy);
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
    public void setColumns(List<String> columns) {
        this.columns = columns;
    }

    public void setGroupBy(String groupBy) {
        this.groupBy = groupBy;
    }
    public void setCommits(boolean commits) {
        this.commits = commits;
    }

    public void setCommitsSince(String commitsSince) {
        this.commitsSince = commitsSince;
    }

    public void setCommitTagPattern(String commitTagPattern) {
        this.commitTagPattern = commitTagPattern;
    }

    public void setCommitSections(List<String> commitSections) {
        this.commitSections = commitSections;
    }

    public void setBasedir(File basedir) {
        this.basedir = basedir;
    }

    public void setScmUrl(String scmUrl) {
        this.scmUrl = scmUrl;
    }
}

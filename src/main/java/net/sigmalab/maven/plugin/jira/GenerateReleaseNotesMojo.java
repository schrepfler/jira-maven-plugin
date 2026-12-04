package net.sigmalab.maven.plugin.jira;

import static java.text.MessageFormat.format;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import net.sigmalab.maven.plugin.jira.client.JiraClient;
import net.sigmalab.maven.plugin.jira.client.JiraException;
import net.sigmalab.maven.plugin.jira.client.JiraIssue;
import net.sigmalab.maven.plugin.jira.client.JiraVersion;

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

    /**
     * Also writes the release notes into the Jira version's description, where Jira's Releases page shows them (on by
     * default). This replaces the description; the previous text is shown in the build log. Jira Cloud allows 16,384
     * bytes there; longer notes are cut at a line, with a note saying so. The notes are written exactly as in the
     * file, so the plain text or Markdown format reads best there. A description that already holds the notes is
     * not sent again. Editing a version needs Jira's Administer Projects permission: when the description cannot be
     * written (no permission, no such version, Jira refuses it), the build only warns.
     * <p>
     * To turn it off: {@code <updateVersionDescription>false</updateVersionDescription>}, or on the command line
     * {@code -Djira.releaseNotes.updateVersionDescription=false}.
     */
    @Parameter(property = "jira.releaseNotes.updateVersionDescription", defaultValue = "true")
    boolean updateVersionDescription = true;

    /** The most Jira Cloud stores in a version description, in UTF-8 bytes. */
    static final int MAX_DESCRIPTION_BYTES = 16384;

    static final String TRUNCATED = "(truncated: the release notes are longer than Jira allows)";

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
    public void doExecute(JiraClient client) throws MojoFailureException {
        // Validate mojo-specific parameters
        validateMojoParameters();
        
        getLog().info("Generating release note ...");
        
        List<JiraIssue> issues = getIssues(client);
        getLog().info("Found " + issues.size() + " issues.");
        commitReport = commits ? readCommits(issues) : null;

        String notes;
        try {
            notes = output(issues);
        }
        catch ( IOException e ) {
            throw new MojoFailureException("Unable to generate release notes: " + e.getMessage(), e);
        }

        if ( updateVersionDescription ) {
            updateVersionDescription(client, notes);
        }
    }

    /**
     * Writes the notes into the description of the release's Jira version, unless it already holds them. Problems
     * only warn: the notes are in the file, and this goal used to need nothing but read access.
     */
    private void updateVersionDescription(JiraClient client, String notes) {
        String name = releaseVersion.replace("-SNAPSHOT", "");
        try {
            JiraVersion version = client.versions(getJiraProjectKey()).stream()
                    .filter(v -> v.name().equalsIgnoreCase(name))
                    .findFirst()
                    .orElse(null);
            if ( version == null ) {
                getLog().warn("Version " + name + " does not exist in Jira project " + getJiraProjectKey()
                        + ", so the release notes are not written into its description.");
                return;
            }
            writeDescription(client, version, notes);
        } catch (JiraException e) {
            String hint = e.status().orElse(0) == 403 || e.status().orElse(0) == 401
                    ? " Editing a version needs Jira's Administer Projects permission." : "";
            getLog().warn("Could not write the release notes into the description of version " + name + " in Jira: "
                    + e.getMessage() + "." + hint + " The notes are in " + targetFile
                    + ". Set updateVersionDescription to false to skip this.");
        }
    }

    private void writeDescription(JiraClient client, JiraVersion version, String notes) {

        String description = description(notes);
        if ( !description.equals(notes) ) {
            getLog().warn("The release notes are longer than a Jira version description allows ("
                    + MAX_DESCRIPTION_BYTES + " bytes); the description holds the first part. The full notes are in "
                    + targetFile + ".");
        }
        if ( sameText(version.description(), description) ) {
            getLog().info("The description of version " + version.name() + " already holds these release notes.");
            return;
        }
        client.updateVersionDescription(version, description);
        getLog().info("Release notes written into the description of version " + version.name() + " in Jira.");
        if ( version.description() != null && !version.description().isBlank() ) {
            getLog().info("Its previous description was: " + version.description());
        }
    }

    /** The notes, cut at a line with a note saying so when they are longer than Jira allows. */
    static String description(String notes) {
        if ( notes.getBytes(StandardCharsets.UTF_8).length <= MAX_DESCRIPTION_BYTES ) {
            return notes;
        }
        int budget = MAX_DESCRIPTION_BYTES - TRUNCATED.getBytes(StandardCharsets.UTF_8).length;
        int cut = 0;
        int used = 0;
        int lineStart = 0;
        for ( int i = notes.indexOf('\n'); i >= 0; i = notes.indexOf('\n', lineStart) ) {
            used += notes.substring(lineStart, i + 1).getBytes(StandardCharsets.UTF_8).length;
            if ( used > budget ) {
                break;
            }
            cut = i + 1;
            lineStart = i + 1;
        }
        return notes.substring(0, cut) + TRUNCATED;
    }

    /** Equal apart from line endings and trailing white space, which Jira may change when it stores the text. */
    private static boolean sameText(String a, String b) {
        return a != null && normalized(a).equals(normalized(b));
    }

    private static String normalized(String text) {
        return text.replace("\r\n", "\n").stripTrailing();
    }

    /**
     * Recover issues from JIRA based on JQL Filter, page by page, up to {@link #maxIssues}.
     * 
     * @return
     */
    private List<JiraIssue> getIssues(JiraClient client) throws MojoFailureException {
        String version = releaseVersion.replace("-SNAPSHOT", "");
        String jql = format(jqlTemplate, getJiraProjectKey(), version);
        getLog().info("Searching for issues matching JQL Query: " + jql);

        IssueSearch.Found found = searchIssues(client, jql, maxIssues);
        if ( found.truncated() ) {
            getLog().warn("The search matched " + found.matched() + " issues; only the first " + found.issues().size()
                    + " are in the release notes. Raise maxIssues to include more.");
        }
        return found.issues();
    }

    private CommitReport commitReport;

    /** The release's commits from git, or null (with a warning) when git cannot provide them. */
    private CommitReport readCommits(List<JiraIssue> issues) {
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
                    issues.stream().map(JiraIssue::key).collect(java.util.stream.Collectors.toList()),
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
     * Writes issues to the target file.
     *
     * @return the release notes as written
     */
    private String output(Iterable<JiraIssue> issues) throws IOException {
        getLog().info("Release notes will be found in: " + targetFile);

        if ( issues == null ) {
            getLog().warn("No Jira issues found.");
        }

        validateOutputFile(targetFile);
        File parent = targetFile.getAbsoluteFile().getParentFile();
        if ( parent != null && !parent.isDirectory() && !parent.mkdirs() ) {
            throw new IOException("Could not create directory " + parent);
        }
        
        // The format is created and the notes are rendered before the file is opened, so a missing or failing
        // format leaves an existing file as it was.
        Generator generator = createGenerator(issues);
        generator.setColumns(columns);
        generator.setCommitReport(commitReport);
        generator.setGroupBy(groupBy);
        StringWriter notes = new StringWriter();
        try ( PrintWriter ps = new PrintWriter(notes) ) {
            generator.output(ps);
        } catch (RuntimeException e) {
            throw new IOException("The format [" + format + "] failed to write the release notes: " + e, e);
        }

        Files.writeString(targetFile.toPath(), notes.toString(), StandardCharsets.UTF_8);
        getLog().info("Release notes generated.");
        return notes.toString();
    }

    /** Creates the built-in or custom {@link Generator} named by {@link #format}. */
    private Generator createGenerator(Iterable<JiraIssue> issues) throws IOException {
        // A custom class is named in full (it has dots); a bare name is one of the built-in formats.
        String className = format.contains(".") ? format : "net.sigmalab.maven.plugin.jira.formats." + format;
        try {
            Class<?> clazz = Class.forName(className);
            if ( !Generator.class.isAssignableFrom(clazz) ) {
                throw new IOException("[" + format + "] is not a release-note format: it must extend "
                        + Generator.class.getName() + ".");
            }
            Constructor<?> constructor;
            try {
                constructor = clazz.getConstructor(Iterable.class, String.class, String.class, String.class);
            } catch (NoSuchMethodException | LinkageError e) {
                // A format written for 0.13 or earlier takes the Atlassian Jira client, which is gone.
                throw new IOException("[" + format + "] has no constructor (Iterable<JiraIssue> issues, String jiraUrl, "
                        + "String beforeText, String afterText). Since 0.14, release-note formats no longer get "
                        + "the Atlassian Jira client: update the class's constructor to this signature and pass "
                        + "the arguments to super (see Release notes > Your own format in the plugin's documentation).",
                        e);
            }
            Generator generator = (Generator) constructor.newInstance(issues, this.getJiraURL(), beforeText, afterText);
            getLog().info("Using " + format + " format for release notes.");
            return generator;
        } catch (ClassNotFoundException e) {
            throw new IOException("Could not find class [" + format + "] to generate the release note.", e);
        } catch (InstantiationException | IllegalAccessException | IllegalArgumentException
                | InvocationTargetException e) {
            throw new IOException("Could not instantiate an instance of [" + format + "].", e);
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

    public void setUpdateVersionDescription(boolean updateVersionDescription) {
        this.updateVersionDescription = updateVersionDescription;
    }
}

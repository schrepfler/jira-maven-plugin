package net.sigmalab.maven.plugin.jira;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.plugins.annotations.Component;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.apache.maven.settings.Proxy;
import org.apache.maven.settings.Server;
import org.apache.maven.settings.Settings;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.apache.maven.settings.building.SettingsProblem;
import org.apache.maven.settings.crypto.DefaultSettingsDecryptionRequest;
import org.apache.maven.settings.crypto.SettingsDecrypter;
import org.apache.maven.settings.crypto.SettingsDecryptionResult;

import net.sigmalab.maven.plugin.jira.client.HttpJiraClient;
import net.sigmalab.maven.plugin.jira.client.HttpProxy;
import net.sigmalab.maven.plugin.jira.client.JiraClient;
import net.sigmalab.maven.plugin.jira.client.JiraException;


import javax.inject.Inject;

/**
 * This class allows the use of {@link JiraClient} in JIRA Actions
 * 
 * @author george
 * @author schrepfler
 * @author dgrierso
 * 
 */
public abstract class AbstractJiraMojo extends AbstractMojo {


    private static final String SCOPE_SESSION = "session";

    private static final String SETTINGS_PAT_ELEMENT = "jiraPersonalAccessToken";

    @Parameter(defaultValue = "${settings}", readonly = true)
    private Settings settings;

    @Inject
    private SettingsDecrypter settingsDecrypter;

    @Parameter(defaultValue = "${session}", readonly = true)
    private MavenSession mavenSession;

    /**
     * The current Maven project.
     */
    @Parameter(defaultValue = "${project}", readonly = true)
    protected MavenProject project;

    /**
     * Server's id in settings.xml to look up username and password.
     **/
    @Parameter
    private String settingsKey;

    /**
     * JIRA Installation URL. If not informed, it will use the
     * project.issueManagement.url info.
     * Not marked required for Maven, so that skip works without it; execute() reports a missing URL.
     **/
    @Parameter(defaultValue = "${project.issueManagement.url}")
    protected String jiraURL;

    /**
     * JIRA Authentication User.
     *
     */
    @Parameter
    protected String jiraUsername;

    /**
     * JIRA Authentication Password.
     * 
     */
    @Parameter
    protected String jiraPassword;

    /**
     * JIRA Personal Access Token.
     *
     */
    @Parameter
    protected String jiraPersonalAccessToken;

    /**
     * JIRA Project Key.
     * 
     */
    @Parameter
    private String jiraProjectKey;

    /**
     * Which Jira deployment {@link #jiraURL} points at, which decides the search API:
     * <ul>
     * <li>auto (the default): Jira Cloud for *.atlassian.net and *.jira.com hosts, otherwise Server / Data Center;
     * a Cloud site on another domain is recognised when it rejects the classic search, which is then retried with
     * Cloud's search;</li>
     * <li>cloud: Jira Cloud, whose classic search endpoint has been removed (searches use /search/jql);</li>
     * <li>server: Jira Server / Data Center.</li>
     * </ul>
     */
    @Parameter(property = "jira.deployment", defaultValue = "auto")
    protected String jiraDeployment;

    /**
     * Returns if this plugin is enabled for this context
     * 
     */
    @Parameter(property = "jira.skip", defaultValue = "false")
    protected boolean skip;

    /**
     * Indicate when to actually execute the goal.
     * <ul>
     * <li>project: always (the default)</li>
     * <li>session: only for the last project of the reactor</li>
     * </ul>
     * 
     */
    @Parameter(defaultValue = "project")
    protected String scope;

    /** Seconds allowed to connect to Jira. */
    @Parameter(property = "jira.connectTimeout", defaultValue = "30")
    protected int connectTimeout = 30;

    /** Seconds allowed for each Jira request. */
    @Parameter(property = "jira.requestTimeout", defaultValue = "60")
    protected int requestTimeout = 60;

    private JiraClient jiraClient;

    private JiraConnectionConfig connectionConfig;

    /**
     * Load username password from settings if user has not set them in JVM
     * properties
     */
    private void loadUserInfoFromSettings() throws MojoExecutionException {
        if ( settingsKey == null ) {
            settingsKey = jiraURL;
        }

        /*
         * If we haven't been supplied with a <jiraProjectKey> configuration
         * parameter then use the settingsKey parameter to figure out the key
         * for the project.
         */
        if ( getJiraProjectKey() == null ) {
            if ( !isBlank(jiraURL) ) {
                JiraUrl.parse(jiraURL).projectKey().ifPresent(this::setJiraProjectKey);
            }
            // If not set, leave as null so validation will fail
        }

        boolean missingSecret = isBlank(jiraPassword) && isBlank(jiraPersonalAccessToken);
        if ( settings == null || (jiraUsername != null && !missingSecret) ) {
            return;
        }

        Server server = settings.getServer(this.settingsKey);
        if ( server == null ) {
            return;
        }

        if ( jiraUsername == null ) {
            jiraUsername = server.getUsername();
        }

        if ( missingSecret ) {
            // A token in the server's <configuration> takes precedence over the server's <password>.
            String token = readSettingsToken(server);
            if ( !isBlank(token) ) {
                jiraPersonalAccessToken = decrypt(token, settingsKey);
            } else if ( server.getPassword() != null ) {
                jiraPassword = decrypt(server.getPassword(), settingsKey);
            }
        }
    }

    /**
     * Reads {@code <jiraPersonalAccessToken>} from the server's {@code <configuration>} in settings.xml.
     */
    private String readSettingsToken(Server server) {
        Object configuration = server.getConfiguration();
        if ( !(configuration instanceof Xpp3Dom) ) {
            return null;
        }
        Xpp3Dom child = ((Xpp3Dom) configuration).getChild(SETTINGS_PAT_ELEMENT);
        return child != null ? child.getValue() : null;
    }

    /**
     * A warning when {@code jiraURL} is the POM's {@code <issueManagement><url>} and its {@code <system>} names a
     * tracker other than Jira (#5).
     */
    static Optional<String> issueManagementWarning(String jiraURL, String system, String issueManagementUrl) {
        if ( isBlank(jiraURL) || isBlank(issueManagementUrl) || isBlank(system)
                || !jiraURL.trim().equals(issueManagementUrl.trim())
                || system.toLowerCase(Locale.ROOT).contains("jira") ) {
            return Optional.empty();
        }
        return Optional.of("jiraURL is taken from the POM's <issueManagement>, but <issueManagement> names "
                + system.trim() + ", not Jira: " + jiraURL.trim() + ". If the build fails to reach Jira, set "
                + "<jiraURL> in the plugin configuration.");
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * Validates that all required parameters are set and valid using immutable parameter objects
     *
     * @throws MojoExecutionException if validation fails
     */
    private void validateParameters() throws MojoExecutionException {
        try {
            JiraCredentials credentials = JiraCredentials.of(jiraUsername, jiraPassword, jiraPersonalAccessToken);
            this.connectionConfig = JiraConnectionConfig.of(jiraURL, getJiraProjectKey(), credentials);
            isJiraCloud(); // rejects an unknown jiraDeployment value
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
    }

    public JiraConnectionConfig getConnectionConfig() {
        return connectionConfig;
    }

    @Override
    public final void execute() throws MojoExecutionException, MojoFailureException {
        Log log = getLog();

        // Skip property
        if ( isSkip() ) {
            log.info("Skipping Plugin execution.");
            return;
        }

        // Scope property
        if ( SCOPE_SESSION.equals(this.scope) ) {
            List<MavenProject> projects = this.mavenSession.getProjects();

            MavenProject lastProject = projects.get(projects.size() - 1);

            if ( lastProject != this.project ) {
                log.info("Skipping waiting for the last Maven session project.");

                return;
            }
        }

        loadUserInfoFromSettings();
        if ( project != null && project.getIssueManagement() != null ) {
            issueManagementWarning(jiraURL, project.getIssueManagement().getSystem(),
                    project.getIssueManagement().getUrl()).ifPresent(log::warn);
        }
        log.debug("JIRA URL    == [" + jiraURL + "]");
        log.debug("JIRA user   == [" + jiraUsername + "]");
        log.debug("PAT         == [" + (jiraPersonalAccessToken != null ? "********" : "null") + "]");
        log.debug("Project key == [" + getJiraProjectKey() + "]");

        // Validate parameters after loading from settings
        validateParameters();

        // Only a client this mojo creates is closed here; an injected one belongs to the caller.
        boolean ownsClient = false;
        try {
            if ( jiraClient == null ) {
                jiraClient = createClient(connectionConfig.getCredentials());
                ownsClient = true;
            }

            log.debug("Starting execution ...");
            doExecute(jiraClient);
            log.debug("All done!");
        } catch (JiraException e) {
            throw new MojoExecutionException(describe(e), e);
        } catch (URISyntaxException e) {
            throw new MojoExecutionException("Invalid JIRA URL: " + jiraURL, e);
        } catch (RuntimeException e) {
            throw new MojoExecutionException("Jira request failed: " + e.getMessage(), e);
        } finally {
            if ( ownsClient ) {
                closeClient();
            }
        }
    }

    private JiraClient createClient(JiraCredentials credentials) throws URISyntaxException, MojoExecutionException {
        URI rootURI = computeRootURI(jiraURL);

        String authorization;
        if ( credentials.usesBearerToken() ) {
            getLog().debug("Authenticating with a bearer personal access token");
            authorization = HttpJiraClient.bearer(credentials.getPersonalAccessToken().get());
        } else {
            String secret = credentials.getPersonalAccessToken().orElseGet(() -> credentials.getPassword().get());
            getLog().debug("Authenticating with HTTP Basic authentication");
            authorization = HttpJiraClient.basic(credentials.getUsername().get(), secret);
        }

        getLog().debug("Jira deployment: " + (isJiraCloud() ? "Cloud" : "Server / Data Center"));
        return new HttpJiraClient(rootURI, authorization, Duration.ofSeconds(Math.max(1, connectTimeout)),
                Duration.ofSeconds(Math.max(1, requestTimeout)), httpProxy(rootURI));
    }

    /**
     * @return true when {@link #jiraDeployment} is cloud, or auto and the Jira URL is an Atlassian Cloud host.
     * @throws IllegalArgumentException for an unknown jiraDeployment value
     */
    public boolean isJiraCloud() {
        String deployment = deployment();
        switch ( deployment ) {
            case "cloud":
                return true;
            case "server":
            case "datacenter":
                return false;
            case "auto":
                String host = jiraURL != null ? URI.create(jiraURL.trim()).getHost() : null;
                if ( host == null ) {
                    return false;
                }
                host = host.toLowerCase(Locale.ROOT);
                return host.endsWith(".atlassian.net") || host.endsWith(".jira.com");
            default:
                throw new IllegalArgumentException("Unknown jiraDeployment '" + jiraDeployment
                        + "'. Use auto, cloud or server.");
        }
    }

    /** True when jiraDeployment says Jira Server / Data Center explicitly, so Cloud-only features are not tried. */
    protected boolean isJiraServerDeployment() {
        String deployment = deployment();
        return "server".equals(deployment) || "datacenter".equals(deployment);
    }

    private String deployment() {
        return isBlank(jiraDeployment) ? "auto" : jiraDeployment.trim().toLowerCase(Locale.ROOT);
    }

    public void setJiraDeployment(String jiraDeployment) {
        this.jiraDeployment = jiraDeployment;
    }

    private void closeClient() {
        try {
            jiraClient.close();
        } finally {
            jiraClient = null;
        }
    }

    private String describe(JiraException e) {
        String status = e.status().isPresent() ? "HTTP " + e.status().getAsInt() : "no HTTP status";
        String hint = "";
        if ( e.status().isPresent() ) {
            int code = e.status().getAsInt();
            if ( code == 401 ) {
                hint = " Check the Jira credentials.";
            } else if ( code == 403 ) {
                hint = " The Jira user lacks permission for this operation.";
            } else if ( code == 404 ) {
                hint = " Check the JIRA URL and project key [" + getJiraProjectKey() + "].";
            }
        }
        return "Jira request failed (" + status + "): " + e.getMessage() + hint;
    }

    private URI computeRootURI(String url) throws URISyntaxException {
        return new URI(JiraUrl.parse(url).root());
    }

    public abstract void doExecute(JiraClient jiraClient) throws MojoFailureException;

    /**
     * Decrypts a value encrypted with {@code mvn --encrypt-password}; plain values are returned unchanged.
     */
    private String decrypt(String value, String serverId) throws MojoExecutionException {
        if ( settingsDecrypter == null || value == null ) {
            return value;
        }

        Server holder = new Server();
        holder.setId(serverId);
        holder.setPassword(value);
        SettingsDecryptionResult result = settingsDecrypter.decrypt(new DefaultSettingsDecryptionRequest(holder));
        failOnProblems(result, "server " + serverId);
        return result.getServer() != null ? result.getServer().getPassword() : value;
    }

    /**
     * A secret that cannot be decrypted fails the build here: sending the encrypted text as the password would only
     * get a puzzling 401 from Jira.
     */
    private void failOnProblems(SettingsDecryptionResult result, String owner) throws MojoExecutionException {
        for ( SettingsProblem problem : result.getProblems() ) {
            if ( problem.getSeverity() == SettingsProblem.Severity.WARNING ) {
                getLog().warn("Decrypting a secret of " + owner + " in settings.xml: " + problem.getMessage());
            } else {
                throw new MojoExecutionException("Could not decrypt a secret of " + owner + " in settings.xml: "
                        + problem.getMessage() + ". Check it was encrypted with this machine's master password "
                        + "(mvn --encrypt-password).", problem.getException());
            }
        }
    }

    /**
     * The proxy of settings.xml to reach this URL through, chosen as Maven chooses one for a repository: an active
     * proxy of the URL's protocol (for https, else one declared as http), unless the host matches its nonProxyHosts.
     */
    static Optional<Proxy> settingsProxy(Settings settings, URI target) {
        if ( settings == null || target.getHost() == null || target.getScheme() == null ) {
            return Optional.empty();
        }
        String scheme = target.getScheme().toLowerCase(Locale.ROOT);
        Proxy fallback = null;
        for ( Proxy proxy : settings.getProxies() ) {
            if ( !proxy.isActive() || isBlank(proxy.getHost()) || isNonProxyHost(proxy.getNonProxyHosts(), target.getHost()) ) {
                continue;
            }
            String protocol = isBlank(proxy.getProtocol()) ? "http" : proxy.getProtocol().trim().toLowerCase(Locale.ROOT);
            if ( protocol.equals(scheme) ) {
                return Optional.of(proxy);
            }
            if ( fallback == null && "https".equals(scheme) && "http".equals(protocol) ) {
                fallback = proxy;
            }
        }
        return Optional.ofNullable(fallback);
    }

    /** @param nonProxyHosts host patterns separated by | or commas, with * as a wildcard, as in settings.xml */
    static boolean isNonProxyHost(String nonProxyHosts, String host) {
        if ( isBlank(nonProxyHosts) ) {
            return false;
        }
        for ( String pattern : nonProxyHosts.split("[|,]") ) {
            if ( pattern.isBlank() ) {
                continue;
            }
            String regex = Pattern.quote(pattern.trim()).replace("*", "\\E.*\\Q");
            if ( Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(host).matches() ) {
                return true;
            }
        }
        return false;
    }

    private HttpProxy httpProxy(URI jira) throws MojoExecutionException {
        Optional<Proxy> configured = settingsProxy(settings, jira);
        if ( configured.isEmpty() ) {
            return null;
        }
        Proxy proxy = configured.get();
        if ( settingsDecrypter != null && proxy.getPassword() != null ) {
            SettingsDecryptionResult result = settingsDecrypter.decrypt(new DefaultSettingsDecryptionRequest(proxy));
            failOnProblems(result, "proxy " + proxy.getId());
            if ( result.getProxy() != null ) {
                proxy = result.getProxy();
            }
        }
        HttpProxy httpProxy = new HttpProxy(proxy.getHost().trim(), proxy.getPort(),
                isBlank(proxy.getUsername()) ? null : proxy.getUsername(), proxy.getPassword());
        getLog().debug("Reaching Jira through the settings.xml proxy " + httpProxy);
        return httpProxy;
    }

    public boolean isSkip() {
        return skip;
    }

    public void setSkip(boolean skip) {
        this.skip = skip;
    }

    /**
     * @return the jiraProjectKey
     */
    public String getJiraProjectKey() {
        return jiraProjectKey;
    }

    /**
     * @return the settingsKey
     */
    public String getSettingsKey() {
        return settingsKey;
    }

    public String getJiraURL() {
        return jiraURL;
    }

    public void setJiraProjectKey(String jiraProjectKey) {
        this.jiraProjectKey = jiraProjectKey;
    }

    public void setJiraPassword(String jiraPassword) {
        this.jiraPassword = jiraPassword;
    }

    public void setJiraPersonalAccessToken(String jiraPersonalAccessToken) {
        this.jiraPersonalAccessToken = jiraPersonalAccessToken;
    }

    public void setJiraURL(String jiraURL) {
        this.jiraURL = jiraURL;
    }

    public void setJiraUser(String jiraUser) {
        this.jiraUsername = jiraUser;
    }

    public void setSettings(Settings settings) {
        this.settings = settings;
    }

    public void setSettingsDecrypter(SettingsDecrypter settingsDecrypter) {
        this.settingsDecrypter = settingsDecrypter;
    }

    public void setSettingsKey(String settingsKey) {
        this.settingsKey = settingsKey;
    }

    /** Uses this client instead of connecting to {@link #jiraURL}; the caller keeps ownership of it. */
    public void setJiraClient(JiraClient jiraClient) {
        this.jiraClient = jiraClient;
    }

    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public void setRequestTimeout(int requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    /**
     * Runs a JQL search with the API of this Jira deployment, page by page, up to {@code maxIssues}.
     *
     * @throws MojoFailureException when Jira rejects the classic search because it is Jira Cloud
     */
    IssueSearch.Found searchIssues(JiraClient client, String jql, int maxIssues) throws MojoFailureException {
        boolean cloud = isJiraCloud();
        try {
            return IssueSearch.search(client, cloud, jql, maxIssues);
        } catch (JiraException e) {
            if ( !cloud && IssueSearch.isRemovedSearchApi(e) && !"server".equals(deployment()) ) {
                getLog().info("Jira rejected the classic search API, so " + getJiraURL() + " is Jira Cloud: "
                        + "searching with /search/jql. Set <jiraDeployment>cloud</jiraDeployment> to skip this step.");
                jiraDeployment = "cloud";
                return IssueSearch.search(client, true, jql, maxIssues);
            }
            if ( !cloud && IssueSearch.isRemovedSearchApi(e) ) {
                throw new MojoFailureException("Jira rejected the classic search API, which Jira Cloud has removed. "
                        + "jiraDeployment is set to server; if " + getJiraURL() + " is a Jira Cloud site, set "
                        + "<jiraDeployment>cloud</jiraDeployment> or auto (or -Djira.deployment=cloud).", e);
            }
            throw e;
        }
    }
}

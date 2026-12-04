package net.sigmalab.maven.plugin.jira.client;

import java.io.IOException;
import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@link JiraClient} over Jira's REST API with the JDK's HTTP client. It calls the same endpoints, with the same
 * parameters, as the Atlassian Jira REST client the plugin used up to 0.13 ({@code rest/api/latest/...}), which work
 * on Jira Server 7+, Data Center and Cloud.
 */
public final class HttpJiraClient implements JiraClient {

    /** Default time allowed to connect to Jira. */
    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(30);
    /** Default time allowed for one request. */
    public static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(60);

    private static final String API = "rest/api/latest/";

    private final URI root;
    private final String authorization;
    private final Duration requestTimeout;
    private final HttpClient http;

    /** The site's ids for Jira Cloud's GraphQL API, looked up once. */
    private String cloudId;
    private String activationId;

    /**
     * @param root the Jira site root, such as {@code https://jira.example.com/jira}
     * @param authorization the Authorization header value: {@link #basic} or {@link #bearer}
     */
    public HttpJiraClient(URI root, String authorization, Duration connectTimeout, Duration requestTimeout) {
        this(root, authorization, connectTimeout, requestTimeout, null);
    }

    /**
     * @param proxy the proxy to use; null for the JVM's default proxy selection (such as {@code -Dhttps.proxyHost})
     */
    public HttpJiraClient(URI root, String authorization, Duration connectTimeout, Duration requestTimeout,
            HttpProxy proxy) {
        String base = Objects.requireNonNull(root, "root").toString();
        this.root = URI.create(base.endsWith("/") ? base : base + "/");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.requestTimeout = requestTimeout != null ? requestTimeout : DEFAULT_REQUEST_TIMEOUT;
        HttpClient.Builder builder = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout != null ? connectTimeout : DEFAULT_CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL);
        if ( proxy == null ) {
            builder.proxy(ProxySelector.getDefault());
        } else {
            builder.proxy(ProxySelector.of(new InetSocketAddress(proxy.host(), proxy.port())));
            if ( proxy.username() != null ) {
                char[] password = proxy.password() != null ? proxy.password().toCharArray() : new char[0];
                builder.authenticator(new Authenticator() {
                    @Override
                    protected PasswordAuthentication getPasswordAuthentication() {
                        // Only for the proxy: Jira's own credentials travel in the Authorization header.
                        return getRequestorType() == RequestorType.PROXY
                                ? new PasswordAuthentication(proxy.username(), password) : null;
                    }
                });
            }
        }
        this.http = builder.build();
    }

    /** HTTP Basic: username and password, or a Jira Cloud account e-mail and API token. */
    public static String basic(String username, String secret) {
        return "Basic " + Base64.getEncoder()
                .encodeToString((username + ":" + secret).getBytes(StandardCharsets.UTF_8));
    }

    /** A Jira Data Center / Server personal access token. Jira Cloud API tokens use {@link #basic} instead. */
    public static String bearer(String token) {
        return "Bearer " + token;
    }

    @Override
    public List<JiraVersion> versions(String projectKey) {
        return JiraJson.versions(send("GET", resolve(API + "project/" + segment(projectKey), null), null)
                .path("versions"));
    }

    @Override
    public JiraVersion createVersion(String projectKey, String name, String description, LocalDate startDate) {
        ObjectNode body = JiraJson.MAPPER.createObjectNode();
        body.put("name", name);
        body.put("project", projectKey);
        if ( description != null ) {
            body.put("description", description);
        }
        if ( startDate != null ) {
            body.put("startDate", startDate.toString());
        }
        body.put("released", false);
        body.put("archived", false);
        return JiraJson.version(send("POST", resolve(API + "version", null), body));
    }

    @Override
    public JiraVersion releaseVersion(String projectKey, JiraVersion version, LocalDate releaseDate) {
        ObjectNode body = JiraJson.MAPPER.createObjectNode();
        body.put("project", projectKey);
        body.put("name", version.name());
        if ( version.description() != null ) {
            body.put("description", version.description());
        }
        body.put("releaseDate", releaseDate.toString());
        body.put("archived", version.archived());
        body.put("released", true);
        return JiraJson.version(send("PUT", versionUri(version), body));
    }

    @Override
    public JiraVersion updateVersionDescription(JiraVersion version, String description) {
        // Jira ignores fields that are not in the request, so only the description changes.
        ObjectNode body = JiraJson.MAPPER.createObjectNode();
        body.put("description", description);
        return JiraJson.version(send("PUT", versionUri(version), body));
    }

    /**
     * Asks Jira Cloud's GraphQL API, on the same site, whether the version can be released. The site's cloud id and
     * Jira activation id make up the version's ARI (Atlassian resource identifier). Only fields that need no
     * experimental opt-in header are required; the release stages are read when Jira allows it.
     */
    @Override
    public Optional<ReleaseReadiness> releaseReadiness(JiraVersion version) {
        if ( version.id() == null ) {
            return Optional.empty();
        }
        if ( cloudId == null ) {
            String id = send("GET", root.resolve("_edge/tenant_info"), null).path("cloudId").asString("");
            if ( id.isEmpty() ) {
                throw new JiraException("Jira did not report a cloud id: it is not Jira Cloud.", null);
            }
            ObjectNode variables = JiraJson.MAPPER.createObjectNode().put("cloudId", id);
            JsonNode tenant = graphQl("query JiraMavenPluginTenant($cloudId: ID!) { tenantContexts(cloudIds: [$cloudId]) "
                    + "{ activationIdByProduct(product: \"jira\") { active } } }", variables);
            String activation = tenant.path("tenantContexts").path(0).path("activationIdByProduct").path("active")
                    .asString("");
            if ( activation.isEmpty() ) {
                throw new JiraException("Jira Cloud did not report the site's Jira activation id.", null);
            }
            cloudId = id;
            activationId = activation;
        }
        ObjectNode variables = JiraJson.MAPPER.createObjectNode()
                .put("id", "ari:cloud:jira:" + cloudId + ":version/activation/" + activationId + "/" + version.id());
        String approval = "releaseApprovalState { approvalsRequired hasApproval canRelease blockedReason }";
        JsonNode found;
        try {
            found = graphQl("query JiraMavenPluginReleaseReadiness($id: ID!) { jira { versionById(id: $id) { " + approval
                    + " stageInfo @optIn(to: \"JiraVersionStageInfoByIds\") { stages currentStage } } } }", variables);
        } catch (JiraException e) {
            // The release stages are an experimental field; ask again without them.
            found = graphQl("query JiraMavenPluginReleaseReadiness($id: ID!) { jira { versionById(id: $id) { " + approval
                    + " } } }", variables);
        }
        JsonNode state = found.path("jira").path("versionById").path("releaseApprovalState");
        if ( !state.isObject() ) {
            throw new JiraException("Jira Cloud did not report whether version " + version.name()
                    + " can be released.", null);
        }
        JsonNode stageInfo = found.path("jira").path("versionById").path("stageInfo");
        List<String> stages = new java.util.ArrayList<>();
        stageInfo.path("stages").forEach(stage -> stages.add(stage.asString("")));
        String currentStage = stageInfo.path("currentStage").isString() ? stageInfo.path("currentStage").stringValue() : null;
        String reason = state.path("blockedReason").isString() ? state.path("blockedReason").stringValue() : null;
        return Optional.of(new ReleaseReadiness(state.path("approvalsRequired").asBoolean(false),
                state.path("hasApproval").asBoolean(false), state.path("canRelease").asBoolean(true), reason, stages,
                currentStage));
    }

    /** A GraphQL query to Jira Cloud's gateway on this site; GraphQL errors become a {@link JiraException}. */
    private JsonNode graphQl(String query, ObjectNode variables) {
        ObjectNode body = JiraJson.MAPPER.createObjectNode().put("query", query);
        body.set("variables", variables);
        JsonNode answer = send("POST", root.resolve("gateway/api/graphql"), body);
        JsonNode errors = answer.path("errors");
        if ( errors.isArray() && !errors.isEmpty() ) {
            List<String> messages = new java.util.ArrayList<>();
            errors.forEach(error -> messages.add(error.path("message").asString("")));
            throw new JiraException("Jira Cloud's GraphQL API answered: " + String.join("; ", messages), null);
        }
        return answer.path("data");
    }

    /**
     * Where a version is updated: under the configured Jira URL, by id. The version's {@code self} link is used only
     * when Jira sent no id, and only if it points at the configured Jira: Jira builds it from its base URL setting,
     * which can name another host (or plain http) behind a reverse proxy, and credentials must not go there.
     */
    private URI versionUri(JiraVersion version) {
        if ( version.id() != null ) {
            return resolve(API + "version/" + version.id(), null);
        }
        URI self = version.self();
        if ( self != null && self.toString().startsWith(root.toString()) ) {
            return self;
        }
        throw new JiraException("Jira reported no id for version '" + version.name() + "', so it cannot be updated.",
                null);
    }

    @Override
    public void setFixVersions(String issueKey, List<Long> versionIds) {
        ObjectNode body = JiraJson.MAPPER.createObjectNode();
        ArrayNode fixVersions = body.putObject("fields").putArray("fixVersions");
        for ( Long id : versionIds ) {
            fixVersions.addObject().put("id", String.valueOf(id));
        }
        send("PUT", resolve(API + "issue/" + segment(issueKey), null), body);
    }

    @Override
    public SearchPage searchServer(String jql, int startAt, int maxResults) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("jql", jql);
        query.put("maxResults", String.valueOf(maxResults));
        query.put("startAt", String.valueOf(startAt));
        query.put("expand", "names");
        return JiraJson.serverPage(send("GET", resolve(API + "search", query), null));
    }

    @Override
    public SearchPage searchCloud(String jql, String nextPageToken, int maxResults) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("jql", jql);
        query.put("maxResults", String.valueOf(maxResults));
        query.put("fields", "*navigable");
        query.put("expand", "names");
        if ( nextPageToken != null ) {
            query.put("nextPageToken", nextPageToken);
        }
        return JiraJson.cloudPage(send("GET", resolve(API + "search/jql", query), null));
    }

    private URI resolve(String path, Map<String, String> query) {
        String q = query == null ? "" : "?" + query.entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue())).collect(Collectors.joining("&"));
        return root.resolve(path + q);
    }

    private static String segment(String value) {
        return encode(value);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private JsonNode send(String method, URI uri, JsonNode body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(requestTimeout)
                .header("Authorization", authorization).header("Accept", "application/json")
                .header("User-Agent", "jira-maven-plugin");
        if ( body != null ) {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));
        } else {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        }

        HttpResponse<String> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new JiraException("Could not reach Jira (" + method + " " + uri + "): " + e, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new JiraException("Interrupted while calling Jira (" + method + " " + uri + ")", e);
        }

        int status = response.statusCode();
        if ( status < 200 || status > 299 ) {
            throw new JiraException(status, JiraJson.errorMessage(response.body()));
        }
        try {
            return JiraJson.parse(response.body());
        } catch (JacksonException e) {
            throw new JiraException("Jira answered " + method + " " + uri + " with something that is not JSON. "
                    + "Check that the Jira URL points at Jira.", e);
        }
    }
}

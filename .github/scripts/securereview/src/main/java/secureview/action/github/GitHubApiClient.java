package secureview.action.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** GitHub REST API를 직접 부르는 클라이언트. 토큰은 로그에 남기지 않는다. */
public final class GitHubApiClient implements GitHubClient {

    private static final int MAX_PAGES = 10;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String apiUrl;
    private final String repo;
    private final int prNumber;
    private final String token;

    public GitHubApiClient(String apiUrl, String repo, int prNumber, String token) {
        this.apiUrl = apiUrl.endsWith("/") ? apiUrl.substring(0, apiUrl.length() - 1) : apiUrl;
        this.repo = repo;
        this.prNumber = prNumber;
        this.token = token;
    }

    @Override
    public String pullRequestDiff() throws GitHubException {
        HttpResponse<String> res = send(request("/pulls/" + prNumber)
                .header("Accept", "application/vnd.github.diff").GET().build());
        if (res.statusCode() == 406) {
            throw new GitHubException(406, "PR이 너무 커서 GitHub가 Diff를 주지 않습니다 (파일 300개 또는 2만 줄 초과)");
        }
        return res.body();
    }

    @Override
    public List<String> reviewCommentBodies() throws GitHubException {
        List<String> bodies = new ArrayList<>();
        for (JsonNode c : getPaged("/pulls/" + prNumber + "/comments")) {
            bodies.add(c.path("body").asText(""));
        }
        return bodies;
    }

    @Override
    public void createReview(String commitId, String body, List<InlineComment> comments) throws GitHubException {
        ObjectNode root = JSON.createObjectNode();
        root.put("commit_id", commitId);
        root.put("event", "COMMENT");
        root.put("body", body);
        ArrayNode arr = root.putArray("comments");
        for (InlineComment c : comments) {
            ObjectNode o = arr.addObject().put("path", c.path());
            if (c.multiLine()) {
                o.put("start_line", c.startLine()).put("start_side", "RIGHT");
            }
            o.put("line", c.line()).put("side", "RIGHT").put("body", c.body());
        }
        sendJson("POST", "/pulls/" + prNumber + "/reviews", root);
    }

    @Override
    public Optional<Long> findIssueComment(String marker) throws GitHubException {
        for (JsonNode c : getPaged("/issues/" + prNumber + "/comments")) {
            if (c.path("body").asText("").contains(marker)) {
                return Optional.of(c.path("id").asLong());
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<String> findIssueCommentBody(String marker) throws GitHubException {
        for (JsonNode c : getPaged("/issues/" + prNumber + "/comments")) {
            String body = c.path("body").asText("");
            if (body.contains(marker)) {
                return Optional.of(body);
            }
        }
        return Optional.empty();
    }

    @Override
    public long createIssueComment(String body) throws GitHubException {
        ObjectNode root = JSON.createObjectNode().put("body", body);
        return parse(sendJson("POST", "/issues/" + prNumber + "/comments", root)).path("id").asLong();
    }

    @Override
    public void updateIssueComment(long commentId, String body) throws GitHubException {
        ObjectNode root = JSON.createObjectNode().put("body", body);
        sendJson("PATCH", "/issues/comments/" + commentId, root);
    }

    @Override
    public void deleteIssueComment(long commentId) throws GitHubException {
        send(request("/issues/comments/" + commentId).DELETE().build());
    }

    private List<JsonNode> getPaged(String path) throws GitHubException {
        List<JsonNode> all = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            HttpResponse<String> res = send(request(path + "?per_page=100&page=" + page).GET().build());
            JsonNode arr = parse(res);
            if (!arr.isArray() || arr.isEmpty()) {
                break;
            }
            arr.forEach(all::add);
            if (arr.size() < 100) {
                break;
            }
        }
        return all;
    }

    private HttpResponse<String> sendJson(String method, String path, JsonNode body) throws GitHubException {
        try {
            return send(request(path)
                    .header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
                    .build());
        } catch (IOException e) {
            throw new GitHubException("요청 JSON을 만들지 못했습니다", e);
        }
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(apiUrl + "/repos/" + repo + path))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "securereview-action");
    }

    private HttpResponse<String> send(HttpRequest req) throws GitHubException {
        HttpResponse<String> res;
        try {
            res = http.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new GitHubException("GitHub에 연결하지 못했습니다: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GitHubException("GitHub 요청이 중단되었습니다", e);
        }
        if (res.statusCode() >= 300 && res.statusCode() != 406) {
            String body = res.body() == null ? "" : res.body();
            String msg = body.length() > 300 ? body.substring(0, 300) + "..." : body;
            throw new GitHubException(res.statusCode(),
                    req.method() + " " + req.uri().getPath() + " → HTTP " + res.statusCode() + ": " + msg);
        }
        return res;
    }

    private static JsonNode parse(HttpResponse<String> res) throws GitHubException {
        try {
            return JSON.readTree(res.body());
        } catch (IOException e) {
            throw new GitHubException("GitHub 응답 JSON을 읽지 못했습니다", e);
        }
    }
}

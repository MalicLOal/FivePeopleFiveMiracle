package secureview.action.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import secureview.action.analysis.StaticFinding;
import secureview.action.diff.AddedLine;

/**
 * 팀 LLM 서버의 {@code POST /internal/review-hunk}를 부르는 진짜 검토기.
 *
 * <p>요청과 응답은 설계 문서 6절 형식에 {@code fix}를 더한 것이다.
 * 내부 키는 {@code X-Internal-Key} 헤더로만 보내고 로그에 남기지 않는다.
 *
 * <p>워크플로 설정: {@code SR_REVIEWER=llm-server}, {@code SR_LLM_URL}(예: http://서버:8081),
 * {@code SR_INTERNAL_KEY}(저장소 Secrets).
 */
public final class LlmServerReviewer implements Reviewer {

    /** ReviewRunner의 Hunk당 제한(90초)보다 조금 짧게 잡아서, 서버가 늦으면 이쪽에서 먼저 끊는다 */
    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(85);

    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient http;
    private final URI endpoint;
    private final String internalKey;
    private final Duration timeout;

    public LlmServerReviewer(String baseUrl, String internalKey) {
        this(baseUrl, internalKey, DEFAULT_TIMEOUT);
    }

    LlmServerReviewer(String baseUrl, String internalKey, Duration timeout) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("SR_LLM_URL이 비어 있어요 (예: http://서버주소:8081)");
        }
        if (internalKey == null || internalKey.isBlank()) {
            throw new IllegalArgumentException("SR_INTERNAL_KEY가 비어 있어요 (저장소 Secrets에 넣어 주세요)");
        }
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.endpoint = URI.create(base + "/internal/review-hunk");
        this.internalKey = internalKey;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public String name() {
        return "llm-server";
    }

    /** LLM 서버는 정적 분석 경고만 판정한다. 경고 없이 보내면 빈 결과만 돌아온다 (TEAM_API.md) */
    @Override
    public boolean needsStaticFindings() {
        return true;
    }

    @Override
    public HunkReviewResponse review(HunkReviewRequest request) throws ReviewException, InterruptedException {
        String body = toJson(request);
        HttpRequest httpRequest = HttpRequest.newBuilder(endpoint)
                .timeout(timeout)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "application/json")
                .header("X-Internal-Key", internalKey)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> res;
        try {
            res = http.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new ReviewException("LLM 서버가 " + timeout.toSeconds() + "초 안에 답하지 않았어요", e);
        } catch (IOException e) {
            throw new ReviewException("LLM 서버에 연결하지 못했어요 (" + e.getClass().getSimpleName() + ")", e);
        }

        if (res.statusCode() != 200) {
            throw new ReviewException("LLM 서버 오류 (HTTP " + res.statusCode() + errorDetail(res.body()) + ")");
        }
        try {
            return fromJson(JSON.readTree(res.body()), request.hunk().id());
        } catch (IOException | RuntimeException e) {
            throw new ReviewException("LLM 서버 응답을 읽지 못했어요 (형식이 설계 문서 6절과 달라요)", e);
        }
    }

    static String toJson(HunkReviewRequest r) {
        ObjectNode root = JSON.createObjectNode();
        root.put("reviewId", r.reviewId());
        ObjectNode hunk = root.putObject("hunk");
        hunk.put("id", r.hunk().id());
        hunk.put("filePath", r.hunk().filePath());
        hunk.put("language", r.language());
        hunk.put("baseSha", r.baseSha());
        hunk.put("headSha", r.headSha());
        hunk.put("newStartLine", r.hunk().newStart());
        hunk.put("newLineCount", r.hunk().newCount());
        hunk.put("patch", r.hunk().header() + "\n" + r.hunk().patch());
        ArrayNode added = hunk.putArray("addedLines");
        for (AddedLine a : r.hunk().addedLines()) {
            added.addObject().put("line", a.line()).put("code", a.code());
        }
        root.put("sourceCode", r.sourceCode());
        // 정적 분석 경고: API 명세 형식 A. LLM은 이 경고만 판정하고 새 경고를 만들지 않는다
        ArrayNode findings = root.putArray("findings");
        for (StaticFinding f : r.findings()) {
            findings.addObject()
                    .put("jobId", r.reviewId())
                    .put("findingId", f.findingId())
                    .put("language", "JAVA")
                    .put("cwe", f.cwe())
                    .put("title", f.title())
                    .put("severity", f.severity())
                    .put("tool", f.tool())
                    .put("ruleId", f.ruleId())
                    .put("toolMessage", f.message())
                    .put("line", f.line())
                    .put("sourcePath", f.path());
        }
        if (r.budgetSec() != null) {
            root.put("budgetSec", r.budgetSec());
        }
        return root.toString();
    }

    static HunkReviewResponse fromJson(JsonNode root, String expectedHunkId) {
        String hunkId = root.path("hunkId").asText(expectedHunkId);
        JsonNode list = root.path("findings");
        if (!list.isMissingNode() && !list.isNull() && !list.isArray()) {
            throw new IllegalArgumentException("findings가 배열이 아니에요");
        }
        List<ReviewFinding> findings = new ArrayList<>();
        for (JsonNode f : list) {
            int line = f.path("line").asInt(0);
            List<Integer> evidence = new ArrayList<>();
            for (JsonNode e : f.path("evidenceLines")) {
                evidence.add(e.asInt());
            }
            findings.add(new ReviewFinding(
                    f.path("id").asText(""),
                    f.path("cwe").asText(""),
                    f.path("severity").asText(""),
                    line,
                    f.path("endLine").asInt(line),
                    f.path("title").asText(""),
                    f.path("verdict").asText(""),   // 모르는 값은 ResultValidator가 판정 불가로 돌린다
                    f.path("confidence").asDouble(0.0),
                    f.path("explanation").asText(""),
                    evidence,
                    f.path("suggestion").asText(""),
                    fix(f.path("fix"))));
        }
        return new HunkReviewResponse(hunkId, findings, root.path("rateLimited").asBoolean(false));
    }

    private static CodeFix fix(JsonNode f) {
        if (f.isMissingNode() || f.isNull() || !f.isObject() || !f.hasNonNull("code")) {
            return null;
        }
        return new CodeFix(f.path("startLine").asInt(0), f.path("endLine").asInt(0), f.path("code").asText());
    }

    /** 서버의 {"error": "...", "message": "..."}에서 사람이 읽을 부분만 뽑는다. 응답 본문을 통째로 싣지 않는다 */
    private static String errorDetail(String body) {
        try {
            JsonNode n = JSON.readTree(body);
            String error = n.path("error").asText("");
            String message = n.path("message").asText("");
            String detail = (error + (message.isEmpty() ? "" : ": " + message)).trim();
            if (detail.isEmpty()) {
                return "";
            }
            return ", " + (detail.length() > 200 ? detail.substring(0, 200) + "…" : detail);
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }
}

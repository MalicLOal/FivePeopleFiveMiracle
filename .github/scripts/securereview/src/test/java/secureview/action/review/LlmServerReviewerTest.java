package secureview.action.review;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import secureview.action.analysis.StaticFinding;
import secureview.action.diff.AddedLine;
import secureview.action.diff.Hunk;

/** 가짜 LLM 서버(로컬 HttpServer)를 띄워 요청 모양과 응답 해석, 실패 처리를 확인한다. */
class LlmServerReviewerTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private String start(int status, String body, AtomicReference<String> seenBody, AtomicReference<String> seenKey,
                         long delayMs) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/review-hunk", ex -> {
            if (seenBody != null) {
                seenBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            }
            if (seenKey != null) {
                seenKey.set(ex.getRequestHeaders().getFirst("X-Internal-Key"));
            }
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    private static HunkReviewRequest request() {
        Hunk hunk = new Hunk("h1", "src/UserDao.java", "@@ -30,2 +31,6 @@", 30, 2, 31, 6,
                List.of(new AddedLine(34, "String sql = \"... \" + name;")), 0, "+String sql = \"... \" + name;");
        return new HunkReviewRequest("pr7-abc", "base1", "head1", "java", hunk, "class UserDao {}");
    }

    @Test
    void 설계_문서_형식으로_요청하고_fix까지_읽는다() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> key = new AtomicReference<>();
        String url = start(200, """
                {"hunkId":"h1","findings":[{"id":"h1:CWE-89:34","cwe":"CWE-89","severity":"HIGH","line":34,
                 "title":"SQL 삽입 가능성","verdict":"TRUE_POSITIVE","confidence":0.9,"explanation":"설명",
                 "evidenceLines":[33,34],"suggestion":"바인딩하세요",
                 "fix":{"startLine":34,"endLine":35,"code":"    PreparedStatement ps = ...;"}}]}
                """, body, key, 0);

        HunkReviewResponse res = new LlmServerReviewer(url, "secret-key").review(request());

        assertEquals("secret-key", key.get());
        JsonNode sent = JSON.readTree(body.get());
        assertEquals("pr7-abc", sent.path("reviewId").asText());
        assertEquals("src/UserDao.java", sent.at("/hunk/filePath").asText());
        assertEquals(31, sent.at("/hunk/newStartLine").asInt());
        assertEquals(34, sent.at("/hunk/addedLines/0/line").asInt());
        assertTrue(sent.at("/hunk/patch").asText().startsWith("@@ -30,2 +31,6 @@"));
        assertEquals("class UserDao {}", sent.path("sourceCode").asText());

        ReviewFinding f = res.findings().get(0);
        assertEquals("h1:CWE-89:34", f.id());
        assertEquals(34, f.line());
        assertEquals(34, f.endLine()); // endLine이 없으면 line과 같게
        assertEquals(List.of(33, 34), f.evidenceLines());
        assertEquals(new CodeFix(34, 35, "    PreparedStatement ps = ...;"), f.fix());
    }

    @Test
    void fix가_null이거나_findings가_비면_그대로_받는다() throws Exception {
        String url = start(200, """
                {"hunkId":"h1","findings":[{"id":"a","line":34,"verdict":"UNDECIDED","fix":null}]}
                """, null, null, 0);
        assertNull(new LlmServerReviewer(url, "k").review(request()).findings().get(0).fix());

        stop();
        String url2 = start(200, "{\"hunkId\":\"h1\",\"findings\":[]}", null, null, 0);
        assertTrue(new LlmServerReviewer(url2, "k").review(request()).findings().isEmpty());
    }

    @Test
    void 서버_오류는_메시지만_담아_ReviewException으로() throws Exception {
        String url = start(400, "{\"error\":\"INVALID_LINE\",\"message\":\"line 99는 Hunk 밖\"}", null, null, 0);
        ReviewException e = assertThrows(ReviewException.class,
                () -> new LlmServerReviewer(url, "k").review(request()));
        assertTrue(e.getMessage().contains("HTTP 400"), e.getMessage());
        assertTrue(e.getMessage().contains("INVALID_LINE"), e.getMessage());
    }

    @Test
    void 형식이_틀린_응답과_시간_초과도_ReviewException으로() throws Exception {
        String url = start(200, "{\"findings\":\"문자열\"}", null, null, 0);
        assertThrows(ReviewException.class, () -> new LlmServerReviewer(url, "k").review(request()));

        stop();
        String slow = start(200, "{}", null, null, 2000);
        ReviewException e = assertThrows(ReviewException.class,
                () -> new LlmServerReviewer(slow, "k", Duration.ofMillis(300)).review(request()));
        assertTrue(e.getMessage().contains("답하지 않았어요"), e.getMessage());
    }

    @Test
    void 주소나_키가_없으면_시작할_때_알려준다() {
        assertThrows(IllegalArgumentException.class, () -> new LlmServerReviewer("", "k"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new LlmServerReviewer("http://x", null));
        assertFalse(e.getMessage().isBlank());
    }

    @Test
    void 정적_분석_경고를_형식_A로_보내고_rateLimited를_읽는다() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        String url = start(200, "{\"hunkId\":\"h1\",\"findings\":[],\"rateLimited\":true}", body, null, 0);
        HunkReviewRequest base = request();
        StaticFinding w = new StaticFinding("sarif-abc", "Semgrep OSS", "rules.sql", "CWE-89", "HIGH",
                "SQL 삽입 (SQL Injection)", "SQL 문장을…", "src/UserDao.java", 34);
        HunkReviewRequest withWarning = new HunkReviewRequest(base.reviewId(), base.baseSha(), base.headSha(),
                base.language(), base.hunk(), base.sourceCode(), List.of(w), 40);

        HunkReviewResponse res = new LlmServerReviewer(url, "k").review(withWarning);

        assertTrue(res.rateLimited());
        JsonNode sent = JSON.readTree(body.get());
        assertEquals(40, sent.path("budgetSec").asInt());
        JsonNode a = sent.at("/findings/0");
        assertEquals("pr7-abc", a.path("jobId").asText());
        assertEquals("sarif-abc", a.path("findingId").asText());
        assertEquals("JAVA", a.path("language").asText());
        assertEquals("CWE-89", a.path("cwe").asText());
        assertEquals("HIGH", a.path("severity").asText());
        assertEquals("Semgrep OSS", a.path("tool").asText());
        assertEquals("rules.sql", a.path("ruleId").asText());
        assertEquals(34, a.path("line").asInt());
        assertEquals("src/UserDao.java", a.path("sourcePath").asText());
    }

    @Test
    void 경고가_없는_요청은_findings가_빈_배열이고_budgetSec가_없다() throws Exception {
        JsonNode sent = JSON.readTree(LlmServerReviewer.toJson(request()));
        assertTrue(sent.path("findings").isArray());
        assertEquals(0, sent.path("findings").size());
        assertTrue(sent.path("budgetSec").isMissingNode());
        assertTrue(new LlmServerReviewer("http://x", "k").needsStaticFindings());
    }
}

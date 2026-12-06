package secureview.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import secureview.action.analysis.StaticFinding;
import secureview.action.analysis.StaticFindings;
import secureview.action.github.FakeGitHubClient;
import secureview.action.github.GitHubClient;
import secureview.action.github.GitHubException;
import secureview.action.github.InlineComment;
import secureview.action.review.HunkReviewRequest;
import secureview.action.review.HunkReviewResponse;
import secureview.action.review.ReviewFinding;
import secureview.action.review.Reviewer;
import secureview.action.review.Verdicts;

/**
 * 정적 분석(SARIF) → LLM 서버 흐름을 데모 PR로 시험한다.
 * demo/semgrep.sarif: CommandRunner 12번 줄(CWE-78), UserDao 35번 줄(CWE-89)
 */
class StaticReviewFlowTest {

    private static final ReviewRunner.PullRequest PR = new ReviewRunner.PullRequest(7, "base000", "head1234567");

    private final List<String> logs = new ArrayList<>();
    private FakeGitHubClient gh;
    private RecordingReviewer reviewer;

    @BeforeEach
    void setUp() throws IOException {
        gh = new FakeGitHubClient(Files.readString(Path.of("demo/sample-pr.diff"), StandardCharsets.UTF_8), logs::add);
        reviewer = new RecordingReviewer();
    }

    private ReviewReport run(GitHubClient client, StaticFindings warnings, ReviewRunner.PullRequest pr) {
        return new ReviewRunner(client, reviewer, SourceProvider.fromDirectory(Path.of("demo/head")),
                ReviewRunner.Settings.defaults(), warnings, logs::add).run(pr);
    }

    private static StaticFindings demoWarnings() {
        return StaticFindings.load("demo/semgrep.sarif", Path.of("demo/head"));
    }

    @Test
    void 경고가_걸린_Hunk만_LLM에_보내고_경고를_함께_보낸다() {
        ReviewReport r = run(gh, demoWarnings(), PR);

        assertEquals(4, r.totalHunks);
        assertEquals(2, reviewer.requests.size(), "CommandRunner, UserDao의 Hunk만");
        assertEquals(2, r.noWarningHunks, "ReportService의 Hunk 2개는 경고가 없어 생략");
        assertEquals(4, r.reviewedHunks);
        assertTrue(reviewer.requests.stream().allMatch(q -> q.findings().size() == 1));
        assertTrue(reviewer.requests.stream().allMatch(q -> q.budgetSec() != null && q.budgetSec() > 0));
        HunkReviewRequest userDao = reviewer.requests.stream()
                .filter(q -> q.hunk().filePath().endsWith("UserDao.java")).findFirst().orElseThrow();
        assertEquals("CWE-89", userDao.findings().get(0).cwe());
        assertEquals(35, userDao.findings().get(0).line());

        assertEquals(2, r.inline.size());
        assertEquals(List.of("Semgrep OSS"), r.staticTools);
        assertNull(r.staticProblem);
        assertFalse(r.stepFailed());

        String summary = gh.statusHistory().get(gh.statusHistory().size() - 1);
        assertTrue(summary.contains("정적 분석 경고 없음 (AI 검토 생략) | 2"), summary);
        assertTrue(summary.contains("정적 분석 `Semgrep OSS`"));
    }

    @Test
    void 정적_분석_결과가_없으면_LLM을_부르지_않고_요약에_경고한다() {
        ReviewReport r = run(gh, StaticFindings.failed("정적 분석 결과 파일을 찾지 못했어요: x.sarif"), PR);

        assertTrue(reviewer.requests.isEmpty());
        assertNotNull(r.staticProblem);
        String summary = gh.statusHistory().get(gh.statusHistory().size() - 1);
        assertTrue(summary.contains("정적 분석 결과를 쓰지 못해서"), summary);
        assertTrue(summary.contains("안전하다는 뜻이 아니에요"));
    }

    @Test
    void 사용_한도에_걸리면_요약에_알린다() {
        reviewer.rateLimited = true;
        run(gh, demoWarnings(), PR);
        String summary = gh.statusHistory().get(gh.statusHistory().size() - 1);
        assertTrue(summary.contains("무료 사용 한도"), summary);
    }

    @Test
    void 포크_PR에서_댓글_권한이_없으면_실패로_치지_않고_이유를_남긴다() {
        GitHubClient readOnly = new ReadOnlyGitHub(gh);
        ReviewReport r = run(readOnly, demoWarnings(), new ReviewRunner.PullRequest(7, "base000", "head1234567", true));

        assertTrue(r.postingDenied);
        assertTrue(r.postingError.contains("포크"), r.postingError);
        assertFalse(r.stepFailed(), "포크 PR의 권한 부족은 기여자 잘못이 아니므로 성공으로 둔다");
    }

    @Test
    void 같은_저장소_PR에서_권한이_없으면_실패로_친다() {
        ReviewReport r = run(new ReadOnlyGitHub(gh), demoWarnings(), PR);
        assertTrue(r.postingDenied);
        assertTrue(r.postingError.contains("pull-requests: write"), r.postingError);
        assertTrue(r.stepFailed());
    }

    @Test
    void 다음_커밋에서_고친_곳을_세어_반영률을_보여_준다() {
        ReviewRunner.PullRequest first = new ReviewRunner.PullRequest(7, "base000", "aaaaaaa1111");
        run(gh, demoWarnings(), first);
        String summary1 = gh.statusHistory().get(gh.statusHistory().size() - 1);
        assertFalse(summary1.contains("지난 리뷰 반영률"), "첫 리뷰는 비교할 게 없다");
        assertTrue(summary1.contains("<!-- securereview-proposed:"), "다음 커밋을 위해 고칠 곳을 숨겨 둔다");

        // 다음 커밋: UserDao의 SQL은 고쳤고(경고 사라짐), CommandRunner는 그대로
        StaticFindings demo = demoWarnings();
        List<StaticFinding> left = demo.all().stream().filter(f -> f.path().endsWith("CommandRunner.java")).toList();
        StaticFindings next = new StaticFindings(true, left, demo.tools(), 0, null);
        ReviewRunner.PullRequest second = new ReviewRunner.PullRequest(7, "base000", "bbbbbbb2222");
        ReviewReport r = run(gh, next, second);

        assertNotNull(r.adoption);
        assertEquals(1, r.adoption.resolved());
        assertEquals(1, r.adoption.remaining());
        String summary2 = gh.statusHistory().get(gh.statusHistory().size() - 1);
        assertTrue(summary2.contains("### 📈 지난 리뷰 반영률"), summary2);
        assertTrue(summary2.contains("지난 커밋 `aaaaaaa`에서 알려 드린 고칠 곳 2곳 중 **1곳을 고쳤어요 (반영률 50%)**"), summary2);

        // 같은 커밋을 다시 돌려도 반영률은 그대로 보인다
        run(gh, next, second);
        String summary3 = gh.statusHistory().get(gh.statusHistory().size() - 1);
        assertTrue(summary3.contains("(반영률 50%)"), summary3);
    }

    /** 경고마다 TRUE_POSITIVE를 돌려주고, 받은 요청을 기록한다 */
    private static final class RecordingReviewer implements Reviewer {
        final List<HunkReviewRequest> requests = new ArrayList<>();
        boolean rateLimited;

        @Override
        public String name() {
            return "llm-server";
        }

        @Override
        public boolean needsStaticFindings() {
            return true;
        }

        @Override
        public synchronized HunkReviewResponse review(HunkReviewRequest request) {
            requests.add(request);
            List<ReviewFinding> out = new ArrayList<>();
            for (StaticFinding f : request.findings()) {
                out.add(new ReviewFinding(request.hunk().id() + ":" + f.cwe() + ":" + f.line(), f.cwe(), f.severity(),
                        f.line(), f.line(), f.title(), Verdicts.TRUE_POSITIVE, 0.9, "설명", List.of(f.line()),
                        "고치는 방법", null));
            }
            return new HunkReviewResponse(request.hunk().id(), out, rateLimited);
        }
    }

    /** 읽기는 되고 쓰기는 403인 GitHub (포크 PR의 GITHUB_TOKEN과 같은 상황) */
    private record ReadOnlyGitHub(FakeGitHubClient inner) implements GitHubClient {
        @Override
        public String pullRequestDiff() throws GitHubException {
            return inner.pullRequestDiff();
        }

        @Override
        public List<String> reviewCommentBodies() throws GitHubException {
            return inner.reviewCommentBodies();
        }

        @Override
        public void createReview(String commitId, String body, List<InlineComment> comments) throws GitHubException {
            throw new GitHubException(403, "Resource not accessible by integration");
        }

        @Override
        public Optional<Long> findIssueComment(String marker) throws GitHubException {
            return inner.findIssueComment(marker);
        }

        @Override
        public Optional<String> findIssueCommentBody(String marker) {
            return inner.findIssueCommentBody(marker);
        }

        @Override
        public long createIssueComment(String body) throws GitHubException {
            throw new GitHubException(403, "Resource not accessible by integration");
        }

        @Override
        public void updateIssueComment(long commentId, String body) throws GitHubException {
            throw new GitHubException(403, "Resource not accessible by integration");
        }

        @Override
        public void deleteIssueComment(long commentId) throws GitHubException {
            throw new GitHubException(403, "Resource not accessible by integration");
        }
    }
}

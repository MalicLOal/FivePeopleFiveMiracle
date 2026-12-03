package secureview.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import secureview.action.diff.HunkFilter;
import secureview.action.github.FakeGitHubClient;
import secureview.action.github.InlineComment;
import secureview.action.review.FakeReviewer;

/**
 * demo/ 의 가짜 PR로 전체 흐름을 시험한다.
 * 가짜 PR 내용: UserDao(SQL 이어 붙이기 + 주석만 바뀐 곳 + 삭제만 한 곳), CommandRunner(새 파일: 명령 삽입,
 * 비밀번호, 오탐 표시), ReportService(검토 실패 표시, Hunk 밖 결과 표시), README.md, application.yml
 */
class ReviewRunnerTest {

    private static final ReviewRunner.PullRequest PR = new ReviewRunner.PullRequest(7, "base000", "head1234567");

    private final List<String> logs = new ArrayList<>();
    private FakeGitHubClient gh;

    @BeforeEach
    void setUp() throws IOException {
        gh = new FakeGitHubClient(Files.readString(Path.of("demo/sample-pr.diff"), StandardCharsets.UTF_8), logs::add);
    }

    private ReviewRunner runner(ReviewRunner.Settings settings) {
        return new ReviewRunner(gh, new FakeReviewer(2_000), SourceProvider.fromDirectory(Path.of("demo/head")),
                settings, logs::add);
    }

    private ReviewReport run() {
        return runner(ReviewRunner.Settings.defaults()).run(PR);
    }

    @Test
    void 가짜_PR_전체_흐름() {
        ReviewReport r = run();

        assertEquals(4, r.totalHunks, "CommandRunner 1 + ReportService 2 + UserDao 1");
        assertEquals(3, r.reviewedHunks);
        assertEquals(1, r.failed.size(), "SR_FAKE_FAIL Hunk");
        assertTrue(r.failed.get(0).reason().contains("SR_FAKE_FAIL"));

        // 인라인: UserDao SQL 이어 붙이기(34번 줄), CommandRunner exec(12번 줄). Hunk마다 댓글 하나
        assertEquals(2, r.inline.size());
        assertEquals(2, r.postedInline);
        assertEquals(2, r.postedComments);
        List<InlineComment> posted = gh.reviews().get(0).comments();
        // 댓글 범위 = 그 Hunk의 첫 추가 줄 ~ 마지막 추가 줄
        assertTrue(posted.stream().anyMatch(c -> c.path().endsWith("UserDao.java") && c.startLine() == 31 && c.line() == 36));
        assertTrue(posted.stream().anyMatch(c -> c.path().endsWith("CommandRunner.java") && c.startLine() == 1 && c.line() == 22));
        assertTrue(posted.stream().allMatch(c -> c.covers(34) || c.covers(12)));
        assertTrue(posted.stream().allMatch(c -> c.body().contains("<!-- securereview-id: ")));
        assertEquals("head1234567", gh.reviews().get(0).commitId());

        assertEquals(1, r.unplaced.size(), "SR_FAKE_OUTSIDE");
        assertEquals(1, r.undecided.size(), "ADMIN_PASSWORD");
        assertEquals(1, r.falsePositive.size(), "SR_FAKE_FP");

        // README.md, application.yml, UserDao의 주석만 바뀐 Hunk, 삭제만 있는 Hunk
        assertEquals(4, r.skipped.size());
        assertFalse(r.stepFailed());
    }

    @Test
    void 진행_상황_댓글이_단계별로_갱신되고_마지막에_요약으로_바뀐다() {
        run();
        List<String> history = gh.statusHistory();
        // 수집 1 + Hunk마다 1(4) + 게시 1 + 요약 1
        assertEquals(7, history.size());
        assertEquals(1, gh.issueComments().size(), "댓글은 하나만 만들고 계속 고쳐 쓴다");

        assertTrue(history.get(0).contains("검토 중") && history.get(0).contains("🔄 진행 중"));
        assertTrue(history.get(1).contains("0/4 완료"));
        assertTrue(history.get(3).contains("2/4 완료") && history.get(3).contains("ReportService.java"));
        assertTrue(history.get(5).contains("3. 댓글 게시 | 🔄 진행 중"));

        String last = history.get(6);
        assertTrue(last.contains("⚠️ SecuReview 검토 결과"), last);
        assertTrue(last.contains("보안 문제 3건"), last);
        assertTrue(last.indexOf("찾은 문제") < last.indexOf("공부하면 좋은 것"), "Hunk 단위 목록이 먼저, 공부거리는 맨 끝");
        assertTrue(last.contains("안전하다는 뜻이 아니에요"), last);
        assertTrue(last.contains(CommentFormatter.STATUS_MARKER));
    }

    @Test
    void 같은_커밋으로_다시_실행하면_인라인_댓글을_중복으로_달지_않는다() {
        run();
        ReviewReport second = run();

        assertEquals(1, gh.reviews().size(), "두 번째 실행에서는 리뷰를 새로 만들지 않음");
        assertEquals(0, second.postedInline);
        assertEquals(2, second.duplicateInline);
        assertEquals(1, gh.issueComments().size(), "상태 댓글도 기존 것을 다시 씀");
        assertTrue(gh.statusHistory().get(gh.statusHistory().size() - 1).contains("이미 단 댓글 2건"));
    }

    @Test
    void 포크_PR처럼_쓰기_권한이_없으면_단계를_실패로_표시한다() {
        gh.denyWrites = true;
        ReviewReport r = run();

        assertNotNull(r.postingError);
        assertTrue(r.postingError.contains("권한"));
        assertTrue(r.stepFailed());
        assertEquals(3, r.reviewedHunks, "댓글을 못 달아도 검토는 끝까지 한다");
        assertTrue(logs.stream().anyMatch(l -> l.contains("진행 상황 댓글을 쓸 수 없어")));
    }

    @Test
    void GitHub가_한_줄을_거절하면_나머지는_달고_그_줄은_요약으로_옮긴다() {
        gh.rejectedLines.add("src/main/java/example/UserDao.java:34");
        ReviewReport r = run();

        assertEquals(1, r.postedInline);
        assertEquals(1, r.inline.size());
        assertEquals(2, r.unplaced.size(), "SR_FAKE_OUTSIDE + 거절된 줄");
        assertFalse(r.stepFailed());
    }

    @Test
    void 검토기가_시간을_넘기면_그_Hunk만_실패로_남긴다() throws IOException {
        String diff = String.join("\n",
                "diff --git a/S.java b/S.java",
                "--- a/S.java",
                "+++ b/S.java",
                "@@ -1,1 +1,2 @@",
                " class S {",
                "+    int x = 1; // SR_FAKE_SLOW",
                "");
        gh = new FakeGitHubClient(diff, logs::add);
        Path dir = Files.createTempDirectory("sr");
        Files.writeString(dir.resolve("S.java"), "class S {\n    int x = 1; // SR_FAKE_SLOW\n}\n");
        ReviewRunner.Settings quick = new ReviewRunner.Settings(HunkFilter.Limits.defaults(), Duration.ofMillis(200), 1_000_000);
        ReviewReport r = new ReviewRunner(gh, new FakeReviewer(5_000), SourceProvider.fromDirectory(dir), quick, logs::add).run(PR);

        assertEquals(1, r.failed.size());
        assertTrue(r.failed.get(0).reason().startsWith("시간 초과"));
        assertEquals(0, r.reviewedHunks);
    }

    @Test
    void Hunk_댓글에_고친_코드와_한_번에_적용하기가_들어간다() {
        run();
        List<InlineComment> posted = gh.reviews().get(0).comments();
        InlineComment dao = posted.stream().filter(c -> c.path().endsWith("UserDao.java")).findFirst().orElseThrow();
        String body = dao.body();

        // 초급자용 설명 순서
        assertTrue(body.contains("**🧐 무엇이 문제인가요?**"), body);
        assertTrue(body.contains("💡 처음 보는 용어: SQL 삽입 (SQL Injection)"), body);
        assertTrue(body.contains("**🛠️ 이렇게 고쳐 보세요**"), body);
        // 바뀌는 줄만 보여 주는 diff
        assertTrue(body.contains("- 34 │         String sql = \"SELECT * FROM users WHERE name = '\" + name + \"'\";"), body);
        assertTrue(body.contains("  31 │ ") && body.contains("  37 │ "), "바꾸는 줄 앞뒤 3줄도 보여 준다: " + body);
        assertTrue(body.contains("📍 `UserDao.java` 34~35번 줄을 바꾸기"), body);
        assertTrue(body.contains("+    │         ps.setString(1, name);"), body);
        // suggestion은 댓글 범위(31~36) 전체를 다시 쓴다: 6줄 → 고친 3줄이 2줄을 대신해 7줄
        int s = body.indexOf("```suggestion\n");
        assertTrue(s >= 0, body);
        String suggestion = body.substring(s + "```suggestion\n".length(), body.indexOf("\n```", s + 1));
        assertEquals(String.join("\n",
                "",
                "    // 이름으로 사용자 찾기 (새 기능)",
                "    public ResultSet findByName(String name) throws SQLException {",
                "        PreparedStatement ps = connection.prepareStatement(\"SELECT * FROM users WHERE name = ?\");",
                "        ps.setString(1, name);",
                "        return ps.executeQuery();",
                "    }"), suggestion);

        InlineComment cmd = posted.stream().filter(c -> c.path().endsWith("CommandRunner.java")).findFirst().orElseThrow();
        assertTrue(cmd.body().contains("new ProcessBuilder(\"zip\", \"archive.zip\", fileName).start();"), cmd.body());
        assertTrue(cmd.body().contains("```suggestion\n"), cmd.body());
    }

    @Test
    void 요약_끝에_공부할_것과_앞으로의_방향이_나온다() {
        run();
        String last = gh.statusHistory().get(gh.statusHistory().size() - 1);

        int learn = last.indexOf("### 📚 이번 PR로 공부하면 좋은 것");
        int habit = last.indexOf("### 🧭 앞으로 이렇게 해 보세요");
        assertTrue(learn > 0 && habit > learn, last);
        assertTrue(last.indexOf("<details><summary>건너뛴 변경") < learn, "공부거리는 요약의 맨 마지막에");
        // CWE-89: 줄 댓글 1 + 위치 확인 필요 1 = 2건이라 맨 앞
        assertTrue(last.contains("#### SQL 삽입 (SQL Injection) · `CWE-89` · 이번 PR에서 2건"), last);
        assertTrue(last.indexOf("CWE-89` · 이번 PR") < last.indexOf("CWE-78` · 이번 PR"), last);
        assertTrue(last.contains("CWE-798` · 이번 PR에서 1건"), "판정 불가도 공부거리에는 넣는다");
        assertTrue(last.contains("cheatsheetseries.owasp.org"), last);
        assertTrue(last.contains("PreparedStatement`와 `?`로 쓰는 습관"), last);
    }

    @Test
    void 작업_폴더_밖의_경로는_읽지_않는다() {
        SourceProvider p = SourceProvider.fromDirectory(Path.of("demo/head"));
        assertTrue(p.read("src/main/java/example/UserDao.java").isPresent());
        assertTrue(p.read("../sample-pr.diff").isEmpty());
    }

    @Test
    void 줄_댓글을_달면_요약은_그_뒤에_새로_달아_맨_아래에_보이게_한다() {
        run();
        assertEquals(1, gh.issueComments().size(), "진행 상황 댓글은 지우고 요약 하나만 남는다");
        assertTrue(logs.stream().anyMatch(l -> l.contains("PR 댓글 삭제")), String.join("\n", logs));
        int review = indexOf(l -> l.contains("인라인 리뷰 게시"));
        int summary = indexOf(l -> l.contains("PR 댓글 작성") && l.contains("검토 결과"));
        assertTrue(review >= 0 && summary > review, "리뷰(줄 댓글) 다음에 요약: " + String.join("\n", logs));
    }

    private int indexOf(java.util.function.Predicate<String> p) {
        for (int i = 0; i < logs.size(); i++) {
            if (p.test(logs.get(i))) {
                return i;
            }
        }
        return -1;
    }
}

package secureview.action;

import secureview.action.validation.FixChecker;
import secureview.action.validation.SemgrepAnalyzer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.function.Consumer;
import secureview.action.analysis.StaticFindings;
import secureview.action.github.FakeGitHubClient;
import secureview.action.github.GitHubApiClient;
import secureview.action.github.GitHubClient;
import secureview.action.review.FakeReviewer;
import secureview.action.review.LlmServerReviewer;
import secureview.action.review.Reviewer;

/**
 * 실행 입구.
 * <pre>
 *   demo [diff파일] [소스폴더]   가짜 PR·가짜 검토기로 전체 흐름 시험 (기본: demo/sample-pr.diff, demo/head)
 *   github                      GitHub Actions 안에서 실행 (환경변수에서 PR 정보를 읽음)
 * </pre>
 */
public final class Main {

    private static final PrintStream OUT = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            OUT.println("사용법: demo [diff파일] [소스폴더]  |  github");
            System.exit(2);
        }
        int code = switch (args[0]) {
            case "demo" -> runDemo(args);
            case "github" -> runGitHub();
            default -> {
                OUT.println("알 수 없는 명령: " + args[0]);
                yield 2;
            }
        };
        System.exit(code);
    }

    // ---------- 데모 ----------

    private static int runDemo(String[] args) throws IOException {
        Path diffFile = Path.of(args.length > 1 ? args[1] : "demo/sample-pr.diff");
        Path sourceDir = Path.of(args.length > 2 ? args[2] : "demo/head");
        Path outDir = Path.of("build/demo-output");
        Files.createDirectories(outDir);

        Consumer<String> log = OUT::println;
        FakeGitHubClient gh = new FakeGitHubClient(Files.readString(diffFile, StandardCharsets.UTF_8), log);
        // 기본은 가짜 검토기. SR_REVIEWER=llm-server와 SR_LLM_URL, SR_INTERNAL_KEY를 주면 진짜 LLM 서버로 데모한다
        // (정적 분석 결과는 SR_SARIF, 없으면 demo/semgrep.sarif)
        Reviewer reviewer = chooseReviewer(System.getenv().getOrDefault("SR_REVIEWER", "fake"));
        StaticFindings warnings = reviewer.needsStaticFindings()
                ? StaticFindings.load(System.getenv().getOrDefault("SR_SARIF", "demo/semgrep.sarif"), sourceDir)
                : StaticFindings.none();
        OUT.println("검토기: " + reviewer.name());
        ReviewRunner runner = new ReviewRunner(gh, reviewer, SourceProvider.fromDirectory(sourceDir),
                ReviewRunner.Settings.defaults(), warnings, log);
        ReviewRunner.PullRequest pr = new ReviewRunner.PullRequest(1, "demobase0000000", "demohead1234567");

        OUT.println("===== 1회차 실행 =====");
        runner.withFixChecker(fixChecker());
        ReviewReport first = runner.run(pr);
        printReport(first);

        OUT.println("\n===== 2회차 실행 (같은 커밋으로 다시 실행: 중복 댓글이 없어야 함) =====");
        ReviewReport second = runner.run(pr);
        printReport(second);

        writeOutputs(gh, outDir);
        OUT.println("\n결과 파일: " + outDir.toAbsolutePath());
        OUT.println("  status-history.md   상태 댓글이 바뀐 순서");
        OUT.println("  final-status.md     마지막 요약 댓글");
        OUT.println("  inline-comments.md  게시한 인라인 댓글");
        return first.stepFailed() ? 1 : 0;
    }

    private static void printReport(ReviewReport r) {
        OUT.println("--- 결과: Hunk " + r.reviewedHunks + "/" + r.totalHunks + " 검토"
                + " | 댓글 단 취약점 " + r.inline.size() + " (새로 게시 " + r.postedInline + "건/댓글 " + r.postedComments
                + "개, 중복 " + r.duplicateInline + ")"
                + " | 위치 확인 필요 " + r.unplaced.size()
                + " | 판정 불가 " + r.undecided.size()
                + " | 오탐 추정 " + r.falsePositive.size()
                + " | 실패 " + r.failed.size()
                + " | 건너뜀 " + r.skipped.size());
    }

    private static void writeOutputs(FakeGitHubClient gh, Path outDir) throws IOException {
        StringBuilder history = new StringBuilder();
        int i = 1;
        for (String body : gh.statusHistory()) {
            history.append("# 상태 댓글 ").append(i++).append("번째 모습\n\n").append(body).append("\n\n---\n\n");
        }
        Files.writeString(outDir.resolve("status-history.md"), history.toString(), StandardCharsets.UTF_8);

        String last = gh.statusHistory().isEmpty() ? "" : gh.statusHistory().get(gh.statusHistory().size() - 1);
        Files.writeString(outDir.resolve("final-status.md"), last, StandardCharsets.UTF_8);

        StringBuilder inline = new StringBuilder();
        for (FakeGitHubClient.PostedReview r : gh.reviews()) {
            inline.append("# 리뷰 (커밋 ").append(r.commitId()).append(")\n\n").append(r.body()).append("\n\n");
            for (var c : r.comments()) {
                String where = c.multiLine() ? c.startLine() + "~" + c.line() + "번 줄" : c.line() + "번 줄";
                inline.append("## `").append(c.path()).append("` ").append(where).append(" (변경 덩어리 댓글)\n\n")
                        .append(c.body()).append("\n\n");
            }
            inline.append("---\n\n");
        }
        Files.writeString(outDir.resolve("inline-comments.md"), inline.toString(), StandardCharsets.UTF_8);
    }

    // ---------- GitHub Actions ----------

    private static int runGitHub() throws IOException {
        String token = requireEnv("GITHUB_TOKEN");
        String repo = requireEnv("GITHUB_REPOSITORY");
        String eventPath = requireEnv("GITHUB_EVENT_PATH");
        String apiUrl = System.getenv().getOrDefault("GITHUB_API_URL", "https://api.github.com");
        // 검토할 PR 코드가 있는 폴더. 워크플로가 검토 프로그램(main)과 PR 코드를 다른 폴더에 받을 때 SR_SOURCE_DIR로 알려 준다
        String sourceDir = System.getenv("SR_SOURCE_DIR");
        String workspace = sourceDir != null && !sourceDir.isBlank()
                ? sourceDir
                : System.getenv().getOrDefault("GITHUB_WORKSPACE", ".");

        JsonNode event = new ObjectMapper().readTree(Path.of(eventPath).toFile());
        JsonNode prNode = event.path("pull_request");
        if (prNode.isMissingNode()) {
            OUT.println("pull_request 이벤트가 아닙니다. 건너뜁니다.");
            return 0;
        }
        String headRepo = prNode.path("head").path("repo").path("full_name").asText("");
        String baseRepo = prNode.path("base").path("repo").path("full_name").asText(repo);
        boolean fromFork = !headRepo.isEmpty() && !headRepo.equalsIgnoreCase(baseRepo);
        ReviewRunner.PullRequest pr = new ReviewRunner.PullRequest(
                prNode.path("number").asInt(),
                prNode.path("base").path("sha").asText(),
                prNode.path("head").path("sha").asText(),
                fromFork);

        Reviewer reviewer = chooseReviewer(System.getenv().getOrDefault("SR_REVIEWER", "fake"));
        StaticFindings warnings = reviewer.needsStaticFindings()
                ? StaticFindings.load(System.getenv("SR_SARIF"), Path.of(workspace))
                : StaticFindings.none();
        ReviewRunner.Settings settings = ReviewRunner.Settings.defaults();
        String budget = System.getenv("SR_REVIEW_BUDGET_SEC");
        if (budget != null && budget.matches("\\d{1,5}")) {
            settings = settings.withReviewBudget(java.time.Duration.ofSeconds(Integer.parseInt(budget)));
        }
        GitHubClient gh = new GitHubApiClient(apiUrl, repo, pr.number(), token);
        ReviewRunner runner = new ReviewRunner(gh, reviewer, SourceProvider.fromDirectory(Path.of(workspace)),
                settings, warnings, OUT::println);

        OUT.println("SecuReview: " + repo + " PR #" + pr.number() + " (head " + pr.headSha() + "), 검토기 " + reviewer.name());
        // pull_request_target으로 돌면 포크 PR에도 쓰기 토큰이 와서 댓글을 달 수 있다
        if (fromFork && !"pull_request_target".equals(System.getenv("GITHUB_EVENT_NAME"))) {
            OUT.println("알림: 포크 저장소(" + headRepo + ")에서 온 PR이에요. GitHub는 포크 PR에 읽기 전용 토큰을 주기 때문에 "
                    + "댓글을 못 달 수 있어요. 그래도 검토는 하고, 결과는 이 실행 화면의 Summary에 남겨요.");
        }
        if (reviewer.name().equals("fake")) {
            OUT.println("알림: 가짜 검토기로 실행 중이에요. 진짜 검토를 하려면 저장소 Secrets에 LLM_API_KEY를 넣어 주세요 (README 참고).");
        }
        runner.withFixChecker(fixChecker());
        ReviewReport report = runner.run(pr);
        printReport(report);

        // 댓글을 못 달았어도 Actions 실행 화면에서는 결과를 볼 수 있게
        String stepSummary = System.getenv("GITHUB_STEP_SUMMARY");
        if (stepSummary != null && !stepSummary.isBlank()) {
            String body = report.fatalError != null
                    ? "## ❌ SecuReview 실패\n\n" + report.fatalError + "\n"
                    : CommentFormatter.summary(report, pr.headSha());
            Files.writeString(Path.of(stepSummary), body + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        return report.stepFailed() ? 1 : 0;
    }

    /**
     * AI 수정안 검사기. SR_SEMGREP_RULES(규칙 파일)와 semgrep 명령이 있을 때만 켠다.
     * 없으면 검사하지 않고 지금처럼 "아직 빌드로 확인하지 않은 코드"라고만 표시한다.
     */
    private static FixChecker fixChecker() {
        SemgrepAnalyzer analyzer = SemgrepAnalyzer.fromEnvironment(System.getenv("SR_SEMGREP_RULES"));
        OUT.println(analyzer == null
                ? "알림: 수정안 자동 검사를 건너뛰어요 (SR_SEMGREP_RULES 또는 semgrep 없음)"
                : "수정안 자동 검사: Java 문법 + Semgrep 재검사 (" + System.getenv("SR_SEMGREP_RULES") + ")");
        return new FixChecker(analyzer == null ? null : analyzer::hits);
    }

    private static Reviewer chooseReviewer(String name) {
        if (name.equals("fake")) {
            return new FakeReviewer();
        }
        if (name.equals("llm-server")) {
            // LLM 서버의 /internal/review-hunk. 워크플로가 같은 러너 안에 서버를 띄우고 주소와 키를 env로 넘긴다
            String url = System.getenv("SR_LLM_URL");
            String key = System.getenv("SR_INTERNAL_KEY");
            if (url == null || url.isBlank() || key == null || key.isBlank()) {
                // 서버를 켜는 단계가 실패했다. 실행 전체를 멈추지 않고, Hunk마다 "검토 실패"로 남겨 PR 요약에서 보이게 한다
                return unavailable("LLM 서버를 켜지 못했어요. Actions 탭의 'LLM 서버 켜기' 단계 로그를 확인해 주세요 (API 키, 모델 이름)");
            }
            return new LlmServerReviewer(url, key);
        }
        // 다른 검토기(외부 AI API 등)는 Reviewer 인터페이스를 구현해서 여기에 추가한다
        throw new IllegalArgumentException("아직 없는 검토기: " + name + " (fake, llm-server 중 하나)");
    }

    /** 쓸 수 없는 검토기. 부를 때마다 이유를 담아 실패한다 */
    private static Reviewer unavailable(String reason) {
        return new Reviewer() {
            @Override
            public String name() {
                return "llm-server";
            }

            @Override
            public boolean needsStaticFindings() {
                return true;
            }

            @Override
            public secureview.action.review.HunkReviewResponse review(secureview.action.review.HunkReviewRequest request)
                    throws secureview.action.review.ReviewException {
                throw new secureview.action.review.ReviewException(reason);
            }
        };
    }

    private static String requireEnv(String name) {
        String v = System.getenv(name);
        if (v == null || v.isBlank()) {
            throw new IllegalStateException("환경변수 " + name + "가 없습니다");
        }
        return v;
    }
}

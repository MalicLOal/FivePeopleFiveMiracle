package secureview.action;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import secureview.action.analysis.StaticFinding;
import secureview.action.analysis.StaticFindings;
import secureview.action.diff.DiffParser;
import secureview.action.diff.FileDiff;
import secureview.action.diff.Hunk;
import secureview.action.diff.HunkFilter;
import secureview.action.github.GitHubClient;
import secureview.action.github.GitHubException;
import secureview.action.github.InlineComment;
import secureview.action.review.HunkReviewRequest;
import secureview.action.review.HunkReviewResponse;
import secureview.action.review.ResultValidator;
import secureview.action.review.ResultValidator.Bucket;
import secureview.action.review.ResultValidator.Placed;
import secureview.action.review.ReviewException;
import secureview.action.review.ReviewFinding;
import secureview.action.review.Reviewer;

/**
 * Action 전체 흐름: Diff 받기 → Hunk 나누기·고르기 → Hunk마다 검토 → 결과 검사 → 댓글 게시.
 * 진행 상황은 {@link StatusReporter}로 PR에 계속 알린다.
 */
public final class ReviewRunner {

    /** @param fromFork 포크 저장소에서 온 PR인지. 이때 GITHUB_TOKEN은 읽기 전용이라 댓글을 못 달 수 있다 */
    public record PullRequest(int number, String baseSha, String headSha, boolean fromFork) {
        public PullRequest(int number, String baseSha, String headSha) {
            this(number, baseSha, headSha, false);
        }
    }

    /**
     * @param reviewBudget PR 한 번의 검토(LLM 호출) 전체 시간 예산. 남은 시간을 요청마다 budgetSec로 보낸다
     */
    public record Settings(HunkFilter.Limits limits, Duration perHunkTimeout, int maxSourceBytes,
                           Duration reviewBudget) {
        public Settings(HunkFilter.Limits limits, Duration perHunkTimeout, int maxSourceBytes) {
            this(limits, perHunkTimeout, maxSourceBytes, Duration.ofMinutes(5));
        }

        public static Settings defaults() {
            return new Settings(HunkFilter.Limits.defaults(), Duration.ofSeconds(90), 1_000_000);
        }

        public Settings withReviewBudget(Duration budget) {
            return new Settings(limits, perHunkTimeout, maxSourceBytes, budget);
        }
    }

    private final GitHubClient gh;
    private final Reviewer reviewer;
    private final SourceProvider sources;
    private final Settings settings;
    private final Consumer<String> log;
    private final StaticFindings staticFindings;
    private final ResultValidator validator = new ResultValidator();

    public ReviewRunner(GitHubClient gh, Reviewer reviewer, SourceProvider sources, Settings settings,
                        Consumer<String> log) {
        this(gh, reviewer, sources, settings, StaticFindings.none(), log);
    }

    /** @param staticFindings 정적 분석 결과 (SARIF). 정적 분석 없이 돌리려면 {@link StaticFindings#none()} */
    public ReviewRunner(GitHubClient gh, Reviewer reviewer, SourceProvider sources, Settings settings,
                        StaticFindings staticFindings, Consumer<String> log) {
        this.gh = gh;
        this.reviewer = reviewer;
        this.sources = sources;
        this.settings = settings;
        this.staticFindings = staticFindings;
        this.log = log;
    }

    public ReviewReport run(PullRequest pr) {
        ReviewReport report = new ReviewReport();
        report.reviewerName = reviewer.name();
        report.fromFork = pr.fromFork();
        report.staticTools.addAll(staticFindings.tools());
        report.staticFindingCount = staticFindings.all().size();
        if (reviewer.needsStaticFindings() && !staticFindings.available()) {
            report.staticProblem = staticFindings.problem() == null ? "정적 분석 결과가 없어요" : staticFindings.problem();
            log.accept("경고: " + report.staticProblem + ". 정적 분석 경고가 없으면 LLM 검토도 하지 않아요");
        } else if (staticFindings.available()) {
            log.accept("정적 분석 " + String.join(", ", staticFindings.tools()) + ": 경고 " + staticFindings.all().size()
                    + "건" + (staticFindings.withoutCwe() > 0 ? " (CWE가 없어 뺀 경고 " + staticFindings.withoutCwe() + "건)" : ""));
        }
        long budgetEnd = System.nanoTime() + settings.reviewBudget().toNanos();
        StatusReporter status = new StatusReporter(gh, pr.headSha(), log);
        status.collecting();

        ExecutorService pool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "reviewer");
            t.setDaemon(true);
            return t;
        });
        try {
            String diff = gh.pullRequestDiff();
            List<FileDiff> files = new DiffParser().parse(diff);
            HunkFilter.Result picked = new HunkFilter(settings.limits()).filter(files);
            report.skipped.addAll(picked.skipped());
            report.totalHunks = picked.selected().size();
            log.accept("파일 " + files.size() + "개, 검토할 Hunk " + report.totalHunks + "개, 건너뜀 "
                    + report.skipped.size() + "건");

            int done = 0;
            for (Hunk hunk : picked.selected()) {
                status.reviewing(done, report.totalHunks, hunk.filePath());
                reviewOne(pool, pr, hunk, report, budgetEnd);
                done++;
            }

            status.posting(report.totalHunks);
            postInline(pr, report);
        } catch (GitHubException e) {
            report.fatalError = e.getMessage();
            log.accept("오류: " + e.getMessage());
            report.elapsed = status.elapsed();
            status.crashed(e.getMessage());
            return report;
        } finally {
            pool.shutdownNow();
        }

        report.elapsed = status.elapsed();
        // 줄 댓글(Hunk 단위)을 새로 달았으면 요약(PR 단위)은 그 아래에 다시 단다. PR 화면에서 줄 댓글이 먼저, 요약이 맨 끝에 보이게
        status.finish(CommentFormatter.summary(report, pr.headSha()), report.postedComments > 0);
        return report;
    }

    private void reviewOne(ExecutorService pool, PullRequest pr, Hunk hunk, ReviewReport report, long budgetEnd) {
        List<StaticFinding> warnings = staticFindings.forHunk(hunk);
        if (reviewer.needsStaticFindings() && warnings.isEmpty()) {
            // LLM 서버는 경고만 판정한다. 경고가 없는 Hunk를 보내면 외부 API 한도만 쓰고 빈 결과가 온다
            report.reviewedHunks++;
            report.noWarningHunks++;
            return;
        }
        long remainingSec = TimeUnit.NANOSECONDS.toSeconds(budgetEnd - System.nanoTime());
        if (remainingSec <= 0) {
            report.budgetExhausted = true;
            report.failed.add(new ReviewReport.FailedHunk(hunk,
                    "PR 전체 시간 예산(" + CommentFormatter.formatDuration(settings.reviewBudget()) + ")을 다 썼어요"));
            return;
        }
        Optional<String> source = sources.read(hunk.filePath());
        if (source.isEmpty()) {
            report.failed.add(new ReviewReport.FailedHunk(hunk, "head 커밋에서 파일을 읽지 못함"));
            return;
        }
        int bytes = source.get().getBytes(StandardCharsets.UTF_8).length;
        if (bytes > settings.maxSourceBytes()) {
            report.failed.add(new ReviewReport.FailedHunk(hunk,
                    "파일이 너무 큼 (" + bytes + "바이트, 한도 " + settings.maxSourceBytes() + ")"));
            return;
        }

        HunkReviewRequest req = new HunkReviewRequest(
                "pr-" + pr.number() + "@" + pr.headSha(), pr.baseSha(), pr.headSha(), "java", hunk, source.get(),
                warnings, (int) Math.min(Integer.MAX_VALUE, remainingSec));
        Future<HunkReviewResponse> future = pool.submit(() -> reviewer.review(req));
        HunkReviewResponse res;
        try {
            res = future.get(settings.perHunkTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            report.failed.add(new ReviewReport.FailedHunk(hunk,
                    "시간 초과 (" + CommentFormatter.formatDuration(settings.perHunkTimeout()) + ")"));
            return;
        } catch (ExecutionException e) {
            Throwable c = e.getCause();
            String reason = c instanceof ReviewException ? c.getMessage() : "검토 중 오류: " + c;
            report.failed.add(new ReviewReport.FailedHunk(hunk, reason));
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            report.failed.add(new ReviewReport.FailedHunk(hunk, "검토가 중단됨"));
            return;
        }

        report.reviewedHunks++;
        report.rateLimited |= res.rateLimited();
        report.sourceByHunk.put(hunk.id(), source.get());
        Map<Bucket, List<Placed>> sorted = validator.classify(hunk, res);
        report.inline.addAll(sorted.get(Bucket.INLINE));
        report.unplaced.addAll(sorted.get(Bucket.UNPLACED));
        report.falsePositive.addAll(sorted.get(Bucket.FALSE_POSITIVE));
        report.undecided.addAll(sorted.get(Bucket.UNDECIDED));
    }

    /** Hunk 하나에 다는 댓글 하나와 거기 담긴 결과들 */
    private record HunkPost(Hunk hunk, List<Placed> items, InlineComment comment) {
    }

    /**
     * 인라인 댓글은 Hunk 하나에 하나만 단다. 범위는 그 Hunk의 첫 추가 줄 ~ 마지막 추가 줄이라
     * GitHub 화면에서는 변경 덩어리가 강조되고 그 바로 아래에 댓글이 붙는다.
     */
    private void postInline(PullRequest pr, ReviewReport report) throws GitHubException {
        if (report.inline.isEmpty()) {
            return;
        }
        Set<String> existing = CommentFormatter.extractFindingKeys(gh.reviewCommentBodies());
        Map<String, List<Placed>> byHunk = new LinkedHashMap<>();
        for (Placed p : report.inline) {
            if (existing.contains(CommentFormatter.findingKey(p.finding().id(), pr.headSha()))) {
                report.duplicateInline++;
            } else {
                byHunk.computeIfAbsent(p.hunk().id(), k -> new ArrayList<>()).add(p);
            }
        }
        if (byHunk.isEmpty()) {
            log.accept("새로 달 인라인 댓글 없음 (중복 " + report.duplicateInline + "건)");
            return;
        }

        List<HunkPost> posts = new ArrayList<>();
        int findingCount = 0;
        for (List<Placed> hunkItems : byHunk.values()) {
            Hunk hunk = hunkItems.get(0).hunk();
            int hunkStart = hunk.addedLines().get(0).line();
            int hunkEnd = hunk.addedLines().get(hunk.addedLines().size() - 1).line();
            String source = report.sourceByHunk.get(hunk.id());
            // 고칠 곳끼리 멀리 떨어져 있으면 댓글을 나눈다. 댓글마다 범위는 실제로 고칠 줄만 감싼다.
            // 그래야 화면에서 그 줄만 강조되고, "한 번에 적용하기"도 바뀌는 줄만 다시 쓴다. 범위는 Hunk 안으로 제한한다
            List<List<ReviewFinding>> groups = CommentFormatter.groupByFix(
                    hunkItems.stream().map(Placed::finding).toList(), source);
            int part = 1;
            for (List<ReviewFinding> findings : groups) {
                List<Placed> items = hunkItems.stream().filter(p -> findings.contains(p.finding())).toList();
                int[] range = CommentFormatter.focusRange(findings, source, hunkStart, hunkEnd);
                String body = CommentFormatter.hunkBody(findings, source, range[0], range[1], pr.headSha(),
                        hunk.filePath(), part++, groups.size());
                posts.add(new HunkPost(hunk, items, new InlineComment(hunk.filePath(), range[0], range[1], body)));
                findingCount += items.size();
            }
        }

        String reviewBody = "SecuReview: 고칠 곳 " + findingCount + "곳에 댓글 " + posts.size() + "개를 달았어요. "
                + "각 댓글 맨 위에 어떤 코드를 어떻게 바꾸면 되는지 있어요. "
                + "이번 PR 전체 리뷰와 공부할 거리는 맨 아래 SecuReview 요약 댓글에 있어요.";
        try {
            gh.createReview(pr.headSha(), reviewBody, posts.stream().map(HunkPost::comment).toList());
            report.postedInline = findingCount;
            report.postedComments = posts.size();
        } catch (GitHubException e) {
            if (e.permissionDenied()) {
                report.postingDenied = true;
                report.postingError = pr.fromFork()
                        ? "포크 저장소에서 온 PR이라 댓글 권한이 없어요 (HTTP " + e.status() + "). GitHub가 포크 PR의 토큰을 읽기 전용으로 주기 때문이에요. 결과는 Actions 실행 화면의 요약(Summary)에서 볼 수 있어요."
                        : "권한이 없어요 (HTTP " + e.status() + "). 워크플로의 permissions에 pull-requests: write가 있는지 확인해 주세요.";
                log.accept("오류: " + report.postingError + " / " + e.getMessage());
                return;
            }
            // 댓글 하나라도 GitHub가 거절하면 리뷰 전체가 실패한다. 하나씩 다시 달고, 안 되는 것만 요약으로 옮긴다.
            log.accept("경고: 리뷰 한 번에 게시 실패 (" + e.getMessage() + "). 하나씩 다시 시도합니다");
            for (HunkPost post : posts) {
                try {
                    gh.createReview(pr.headSha(), reviewBody, List.of(post.comment()));
                    report.postedInline += post.items().size();
                    report.postedComments++;
                } catch (GitHubException single) {
                    report.inline.removeAll(post.items());
                    report.unplaced.addAll(post.items());
                    log.accept("경고: " + post.hunk().location() + " 댓글 실패 → 요약으로 이동");
                }
            }
        }
    }
}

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

    public record PullRequest(int number, String baseSha, String headSha) {
    }

    public record Settings(HunkFilter.Limits limits, Duration perHunkTimeout, int maxSourceBytes) {
        public static Settings defaults() {
            return new Settings(HunkFilter.Limits.defaults(), Duration.ofSeconds(90), 1_000_000);
        }
    }

    private final GitHubClient gh;
    private final Reviewer reviewer;
    private final SourceProvider sources;
    private final Settings settings;
    private final Consumer<String> log;
    private final ResultValidator validator = new ResultValidator();

    public ReviewRunner(GitHubClient gh, Reviewer reviewer, SourceProvider sources, Settings settings,
                        Consumer<String> log) {
        this.gh = gh;
        this.reviewer = reviewer;
        this.sources = sources;
        this.settings = settings;
        this.log = log;
    }

    public ReviewReport run(PullRequest pr) {
        ReviewReport report = new ReviewReport();
        report.reviewerName = reviewer.name();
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
                reviewOne(pool, pr, hunk, report);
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
        status.finish(CommentFormatter.summary(report, pr.headSha()));
        return report;
    }

    private void reviewOne(ExecutorService pool, PullRequest pr, Hunk hunk, ReviewReport report) {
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
                "pr-" + pr.number() + "@" + pr.headSha(), pr.baseSha(), pr.headSha(), "java", hunk, source.get());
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
        for (List<Placed> items : byHunk.values()) {
            Hunk hunk = items.get(0).hunk();
            int start = hunk.addedLines().get(0).line();
            int end = hunk.addedLines().get(hunk.addedLines().size() - 1).line();
            List<ReviewFinding> findings = items.stream().map(Placed::finding).toList();
            String body = CommentFormatter.hunkBody(findings, report.sourceByHunk.get(hunk.id()), start, end, pr.headSha());
            posts.add(new HunkPost(hunk, items, new InlineComment(hunk.filePath(), start, end, body)));
            findingCount += items.size();
        }

        String reviewBody = "SecuReview가 변경 덩어리 " + posts.size() + "곳에서 보안 문제 " + findingCount + "건을 찾았어요. "
                + "각 댓글에 고친 코드가 들어 있어요. 전체 요약과 공부할 거리는 PR 대화 탭의 SecuReview 댓글을 보세요.";
        try {
            gh.createReview(pr.headSha(), reviewBody, posts.stream().map(HunkPost::comment).toList());
            report.postedInline = findingCount;
            report.postedComments = posts.size();
        } catch (GitHubException e) {
            if (e.permissionDenied()) {
                report.postingError = "권한이 없어요 (HTTP " + e.status() + "). 포크에서 온 PR이면 GITHUB_TOKEN이 읽기 전용이에요.";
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

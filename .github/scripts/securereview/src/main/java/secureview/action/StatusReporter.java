package secureview.action;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Consumer;
import secureview.action.CommentFormatter.Phase;
import secureview.action.github.GitHubClient;
import secureview.action.github.GitHubException;

/**
 * PR 대화 탭에 "지금 무엇을 하는 중인지" 댓글 하나를 띄우고 계속 고쳐 쓴다.
 * 검토가 오래 걸려도 사용자가 멈춘 건지 진행 중인지 알 수 있게 하려는 것.
 * 끝나면 같은 댓글이 결과 요약으로 바뀐다.
 *
 * <p>상태 댓글을 못 쓰는 상황(포크 PR 권한 부족 등)이어도 검토 자체는 계속한다.
 */
public final class StatusReporter {

    private final GitHubClient gh;
    private final String headSha;
    private final Consumer<String> log;
    private final Instant started = Instant.now();
    private Long commentId;
    private boolean disabled;

    public StatusReporter(GitHubClient gh, String headSha, Consumer<String> log) {
        this.gh = gh;
        this.headSha = headSha;
        this.log = log;
    }

    public void collecting() {
        try {
            Optional<Long> existing = gh.findIssueComment(CommentFormatter.STATUS_MARKER);
            commentId = existing.orElse(null);
        } catch (GitHubException e) {
            log.accept("경고: 기존 상태 댓글을 찾지 못했습니다 (" + e.getMessage() + ")");
        }
        write(CommentFormatter.running(Phase.COLLECTING, 0, 0, null, elapsed(), headSha));
    }

    public void reviewing(int done, int total, String currentFile) {
        log.accept("검토 " + (done + 1) + "/" + total + ": " + currentFile);
        write(CommentFormatter.running(Phase.REVIEWING, done, total, currentFile, elapsed(), headSha));
    }

    public void posting(int total) {
        write(CommentFormatter.running(Phase.POSTING, total, total, null, elapsed(), headSha));
    }

    public void finish(String summaryBody) {
        finish(summaryBody, false);
    }

    /**
     * @param moveToEnd true면 진행 상황 댓글을 지우고 요약을 새 댓글로 단다. PR 대화 탭은 시간순이라,
     *                  이렇게 해야 방금 단 줄 댓글(리뷰)보다 요약이 아래(마지막)에 온다. 지우지 못하면 그 자리에서 고쳐 쓴다
     */
    public void finish(String summaryBody, boolean moveToEnd) {
        if (moveToEnd && !disabled && commentId != null) {
            try {
                gh.deleteIssueComment(commentId);
                commentId = null;
            } catch (GitHubException e) {
                log.accept("경고: 진행 상황 댓글을 지우지 못해 그 자리에 요약을 씁니다 (" + e.getMessage() + ")");
            }
        }
        write(summaryBody);
    }

    public void crashed(String message) {
        write(CommentFormatter.crashed(message, elapsed(), headSha));
    }

    public Duration elapsed() {
        return Duration.between(started, Instant.now());
    }

    private void write(String body) {
        if (disabled) {
            return;
        }
        try {
            if (commentId == null) {
                commentId = gh.createIssueComment(body);
            } else {
                gh.updateIssueComment(commentId, body);
            }
        } catch (GitHubException e) {
            disabled = true;
            String hint = e.permissionDenied()
                    ? " → 댓글 쓰기 권한이 없어요. 포크에서 온 PR이면 정상이고, 결과는 Actions 실행 화면의 Summary에 남겨요"
                    : "";
            log.accept("경고: 진행 상황 댓글을 쓸 수 없어 이후 갱신을 멈춥니다 (" + e.getMessage() + ")" + hint);
        }
    }
}

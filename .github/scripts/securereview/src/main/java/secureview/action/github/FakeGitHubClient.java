package secureview.action.github;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 가짜 GitHub. 진짜 PR 없이 데모와 테스트를 돌리려고 만든 것.
 * 게시한 댓글을 메모리에 쌓아 두고, 실패 상황(권한 부족, 잘못된 줄)도 흉내 낼 수 있다.
 */
public final class FakeGitHubClient implements GitHubClient {

    public record PostedReview(String commitId, String body, List<InlineComment> comments) {
    }

    private final String diff;
    private final Consumer<String> log;

    private final Map<Long, String> issueComments = new LinkedHashMap<>();
    private final List<String> statusHistory = new ArrayList<>();
    private final List<PostedReview> reviews = new ArrayList<>();
    private long nextId = 1000;

    /** true면 쓰기 요청을 403으로 거절 (포크 PR 흉내) */
    public boolean denyWrites;
    /** 댓글 범위에 "경로:줄"이 들어 있는 리뷰는 422로 거절 (GitHub가 그 줄에 댓글을 못 다는 경우 흉내) */
    public final Set<String> rejectedLines = new HashSet<>();

    public FakeGitHubClient(String diff, Consumer<String> log) {
        this.diff = diff;
        this.log = log;
    }

    @Override
    public String pullRequestDiff() {
        return diff;
    }

    @Override
    public List<String> reviewCommentBodies() {
        List<String> bodies = new ArrayList<>();
        for (PostedReview r : reviews) {
            for (InlineComment c : r.comments()) {
                bodies.add(c.body());
            }
        }
        return bodies;
    }

    @Override
    public void createReview(String commitId, String body, List<InlineComment> comments) throws GitHubException {
        checkWrite("POST /pulls/1/reviews");
        for (InlineComment c : comments) {
            for (int l = c.startLine(); l <= c.line(); l++) {
                if (rejectedLines.contains(c.path() + ":" + l)) {
                    throw new GitHubException(422, "Unprocessable Entity: " + c.path() + ":" + l
                            + " 줄은 이 PR의 Diff에 없습니다");
                }
            }
        }
        reviews.add(new PostedReview(commitId, body, List.copyOf(comments)));
        log.accept("[가짜 GitHub] 인라인 리뷰 게시: 댓글 " + comments.size() + "건");
    }

    @Override
    public Optional<Long> findIssueComment(String marker) {
        return issueComments.entrySet().stream()
                .filter(e -> e.getValue().contains(marker))
                .map(Map.Entry::getKey)
                .findFirst();
    }

    @Override
    public Optional<String> findIssueCommentBody(String marker) {
        return issueComments.values().stream().filter(b -> b.contains(marker)).findFirst();
    }

    @Override
    public long createIssueComment(String body) throws GitHubException {
        checkWrite("POST /issues/1/comments");
        long id = nextId++;
        issueComments.put(id, body);
        statusHistory.add(body);
        log.accept("[가짜 GitHub] PR 댓글 작성 #" + id + ": " + firstLine(body));
        return id;
    }

    @Override
    public void updateIssueComment(long commentId, String body) throws GitHubException {
        checkWrite("PATCH /issues/comments/" + commentId);
        issueComments.put(commentId, body);
        statusHistory.add(body);
        log.accept("[가짜 GitHub] PR 댓글 갱신 #" + commentId + ": " + firstLine(body));
    }

    @Override
    public void deleteIssueComment(long commentId) throws GitHubException {
        checkWrite("DELETE /issues/comments/" + commentId);
        issueComments.remove(commentId);
        log.accept("[가짜 GitHub] PR 댓글 삭제 #" + commentId);
    }

    private void checkWrite(String what) throws GitHubException {
        if (denyWrites) {
            throw new GitHubException(403, what + " → HTTP 403: Resource not accessible by integration");
        }
    }

    private static String firstLine(String body) {
        int nl = body.indexOf('\n');
        return nl < 0 ? body : body.substring(0, nl);
    }

    public List<PostedReview> reviews() {
        return reviews;
    }

    public Map<Long, String> issueComments() {
        return issueComments;
    }

    /** 상태 댓글이 만들어지고 갱신된 순서대로의 본문 */
    public List<String> statusHistory() {
        return statusHistory;
    }
}

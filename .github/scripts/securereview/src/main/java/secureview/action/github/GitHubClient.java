package secureview.action.github;

import java.util.List;
import java.util.Optional;

/** Action이 쓰는 GitHub 기능만 모은 인터페이스. 진짜는 {@link GitHubApiClient}, 시험용은 {@link FakeGitHubClient}. */
public interface GitHubClient {

    /** 이 PR의 Unified Diff 전체 */
    String pullRequestDiff() throws GitHubException;

    /** 이 PR에 이미 달린 인라인 리뷰 댓글 본문들 (중복 확인용) */
    List<String> reviewCommentBodies() throws GitHubException;

    /** 인라인 댓글 여러 개를 리뷰 하나로 묶어 게시 */
    void createReview(String commitId, String body, List<InlineComment> comments) throws GitHubException;

    /** PR 대화 탭 댓글 중 marker가 들어 있는 것의 id */
    Optional<Long> findIssueComment(String marker) throws GitHubException;

    /** marker가 들어 있는 PR 대화 댓글의 본문 (반영률 계산에 지난 요약을 읽을 때 쓴다) */
    Optional<String> findIssueCommentBody(String marker) throws GitHubException;

    long createIssueComment(String body) throws GitHubException;

    void updateIssueComment(long commentId, String body) throws GitHubException;

    void deleteIssueComment(long commentId) throws GitHubException;
}

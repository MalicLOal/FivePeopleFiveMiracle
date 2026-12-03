package secureview.action.review;

/**
 * Hunk 하나를 검토하는 부품. Action은 이 인터페이스만 보고 동작한다.
 *
 * <p>지금은 {@link FakeReviewer}(가짜 입력용)만 있다. 외부 AI API를 부르는 진짜 검토기는
 * 이 인터페이스를 구현해서 끼워 넣으면 되고, Action 쪽 코드는 바꿀 필요가 없다.
 */
public interface Reviewer {

    /** 로그와 요약 댓글에 보일 이름. 예: "fake", "claude-api" */
    String name();

    HunkReviewResponse review(HunkReviewRequest request) throws ReviewException, InterruptedException;
}

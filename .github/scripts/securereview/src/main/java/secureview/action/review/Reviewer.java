package secureview.action.review;

/**
 * Hunk 하나를 검토하는 부품. Action은 이 인터페이스만 보고 동작한다.
 *
 * <p>{@link FakeReviewer}(데모·키가 없을 때)와 {@link LlmServerReviewer}(팀 LLM 서버)가 있다.
 * 다른 검토기도 이 인터페이스를 구현해서 끼워 넣으면 되고, Action 쪽 코드는 바꿀 필요가 없다.
 */
public interface Reviewer {

    /** 로그와 요약 댓글에 보일 이름. 예: "fake", "claude-api" */
    String name();

    HunkReviewResponse review(HunkReviewRequest request) throws ReviewException, InterruptedException;

    /**
     * 정적 분석 경고가 있어야 판정할 수 있는 검토기인지. true면 경고가 없는 Hunk는 부르지 않고
     * "정적 분석 경고 없음"으로 넘긴다 (외부 API 사용 한도를 아끼려는 것).
     */
    default boolean needsStaticFindings() {
        return false;
    }
}

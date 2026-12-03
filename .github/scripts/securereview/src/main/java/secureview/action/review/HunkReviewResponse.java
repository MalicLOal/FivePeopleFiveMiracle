package secureview.action.review;

import java.util.List;

/**
 * 검토기 출력. Hunk 하나에 대한 결과 목록 (없으면 빈 목록).
 *
 * @param rateLimited 이 Hunk를 검토하는 동안 외부 LLM API 사용 한도(429)에 걸렸는지. 요약 댓글에 알린다
 */
public record HunkReviewResponse(String hunkId, List<ReviewFinding> findings, boolean rateLimited) {

    public HunkReviewResponse {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public HunkReviewResponse(String hunkId, List<ReviewFinding> findings) {
        this(hunkId, findings, false);
    }
}

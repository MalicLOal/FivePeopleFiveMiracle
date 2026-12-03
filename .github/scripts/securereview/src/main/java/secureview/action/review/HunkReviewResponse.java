package secureview.action.review;

import java.util.List;

/** 검토기 출력. Hunk 하나에 대한 결과 목록 (없으면 빈 목록). */
public record HunkReviewResponse(String hunkId, List<ReviewFinding> findings) {

    public HunkReviewResponse {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}

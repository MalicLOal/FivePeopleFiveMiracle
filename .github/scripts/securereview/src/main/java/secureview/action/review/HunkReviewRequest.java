package secureview.action.review;

import java.util.List;
import secureview.action.analysis.StaticFinding;
import secureview.action.diff.Hunk;

/**
 * 검토기에 넘기는 입력. 설계 문서 6절 "요청"에 LLM 서버 TEAM_API의 findings, budgetSec를 더했다.
 *
 * @param reviewId   실행 식별자 (PR 번호 + head SHA)
 * @param language   지금은 "java"만
 * @param hunk       검토할 Hunk (추가된 줄과 새 줄 번호 포함)
 * @param sourceCode head 커밋 기준 파일 전체. 프롬프트에는 구분자로 감싸 데이터로만 넣어야 한다
 * @param findings   이 Hunk의 추가된 줄에 걸린 정적 분석 경고. LLM 서버는 이 경고만 판정한다
 * @param budgetSec  PR 전체 시간 예산 중 남은 초. null이면 서버 기본값
 */
public record HunkReviewRequest(
        String reviewId,
        String baseSha,
        String headSha,
        String language,
        Hunk hunk,
        String sourceCode,
        List<StaticFinding> findings,
        Integer budgetSec) {

    public HunkReviewRequest {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    /** 정적 분석 없이 만드는 요청 (가짜 검토기, 이전 테스트) */
    public HunkReviewRequest(String reviewId, String baseSha, String headSha, String language, Hunk hunk,
                             String sourceCode) {
        this(reviewId, baseSha, headSha, language, hunk, sourceCode, List.of(), null);
    }
}

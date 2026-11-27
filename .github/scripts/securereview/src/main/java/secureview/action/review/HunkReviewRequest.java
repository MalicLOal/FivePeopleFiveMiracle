package secureview.action.review;

import secureview.action.diff.Hunk;

/**
 * 검토기에 넘기는 입력. 설계 문서 6절 "요청"과 같은 내용.
 *
 * @param reviewId   실행 식별자 (PR 번호 + head SHA)
 * @param language   지금은 "java"만
 * @param hunk       검토할 Hunk (추가된 줄과 새 줄 번호 포함)
 * @param sourceCode head 커밋 기준 파일 전체. 프롬프트에는 구분자로 감싸 데이터로만 넣어야 한다
 */
public record HunkReviewRequest(
        String reviewId,
        String baseSha,
        String headSha,
        String language,
        Hunk hunk,
        String sourceCode) {
}

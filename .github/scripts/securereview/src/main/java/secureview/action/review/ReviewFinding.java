package secureview.action.review;

import java.util.List;

/**
 * 검토기가 찾은 결과 하나. 설계 문서 6절 "응답"의 findings 항목과 같은 내용.
 *
 * @param id         결과 식별자. 같은 결과는 재실행해도 같은 값이어야 중복 댓글을 막을 수 있다
 * @param line       head 기준 새 파일 줄 번호. 인라인 댓글 위치
 * @param verdict    {@link Verdicts} 세 가지 중 하나
 * @param confidence 0.0 ~ 1.0
 */
public record ReviewFinding(
        String id,
        String cwe,
        String severity,
        int line,
        int endLine,
        String title,
        String verdict,
        double confidence,
        String explanation,
        List<Integer> evidenceLines,
        String suggestion) {

    public ReviewFinding {
        evidenceLines = evidenceLines == null ? List.of() : List.copyOf(evidenceLines);
    }

    public ReviewFinding withVerdict(String newVerdict) {
        return new ReviewFinding(id, cwe, severity, line, endLine, title, newVerdict, confidence,
                explanation, evidenceLines, suggestion);
    }
}

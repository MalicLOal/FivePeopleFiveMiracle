package secureview.action.review;

import java.util.List;

/**
 * 검토기가 찾은 결과 하나. 설계 문서 6절 "응답"의 findings 항목과 같은 내용에 fix를 더했다.
 *
 * <p>읽는 사람은 초급 개발자다. explanation과 suggestion은 전문 용어 없이 쉬운 말로 쓴다.
 *
 * @param id          결과 식별자. 같은 결과는 재실행해도 같은 값이어야 중복 댓글을 막을 수 있다
 * @param line        head 기준 새 파일 줄 번호. 문제가 있는 줄
 * @param verdict     {@link Verdicts} 세 가지 중 하나
 * @param confidence  0.0 ~ 1.0
 * @param explanation 무엇이 문제이고 왜 위험한지 (쉬운 말로)
 * @param suggestion  어떻게 고치면 되는지 (쉬운 말로)
 * @param fix         바로 반영할 수 있는 고친 코드. 만들지 못했으면 null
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
        String suggestion,
        CodeFix fix) {

    public ReviewFinding {
        evidenceLines = evidenceLines == null ? List.of() : List.copyOf(evidenceLines);
    }

    public ReviewFinding withVerdict(String newVerdict) {
        return new ReviewFinding(id, cwe, severity, line, endLine, title, newVerdict, confidence,
                explanation, evidenceLines, suggestion, fix);
    }
}

package secureview.action.analysis;

/**
 * 정적 분석 도구가 찾은 경고 하나. LLM 서버에는 API 명세 "형식 A"로 바꿔 보낸다.
 *
 * <p>어떤 도구(Semgrep, CodeQL, PMD, SpotBugs …)에서 왔든 SARIF 파일만 있으면 이 모양으로 바꿀 수 있어서,
 * 팀이 정적 분석 도구를 바꿔도 Action 코드는 그대로 쓴다.
 *
 * @param findingId 재실행해도 같은 값 (도구·규칙·파일·줄로 만든 해시)
 * @param tool      도구 이름. 예: "Semgrep OSS", "CodeQL"
 * @param ruleId    도구의 규칙 이름
 * @param cwe       "CWE-89" 형식. LLM 서버가 CWE별로 판정하므로 CWE가 없는 경고는 만들지 않는다
 * @param severity  "HIGH", "MEDIUM", "LOW"
 * @param title     규칙의 짧은 설명
 * @param message   도구가 이 위치에 남긴 설명
 * @param path      저장소 기준 상대 경로 (Hunk의 filePath와 같은 모양)
 * @param line      head 기준 줄 번호 (1부터)
 */
public record StaticFinding(
        String findingId,
        String tool,
        String ruleId,
        String cwe,
        String severity,
        String title,
        String message,
        String path,
        int line) {
}

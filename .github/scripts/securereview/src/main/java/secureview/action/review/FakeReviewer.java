package secureview.action.review;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import secureview.action.diff.AddedLine;
import secureview.action.diff.Hunk;

/**
 * 가짜 검토기. 외부 AI 없이 Action 전체 흐름을 시험하려고 만든 것으로, 정규식 몇 개로 흉내만 낸다.
 * 설명에는 항상 "[가짜 판정]"이 붙는다.
 *
 * <p>규칙
 * <ul>
 *   <li>SQL 문자열을 + 로 이어 붙임 → CWE-89 TRUE_POSITIVE</li>
 *   <li>exec(... + ...) → CWE-78 TRUE_POSITIVE</li>
 *   <li>password/secret 같은 이름에 문자열을 바로 넣음 → CWE-798 UNDECIDED</li>
 * </ul>
 *
 * <p>시험용 표시 (코드 줄에 주석으로 넣는다)
 * <ul>
 *   <li>SR_FAKE_FP: 그 줄의 결과를 LIKELY_FALSE_POSITIVE로</li>
 *   <li>SR_FAKE_OUTSIDE: Hunk 밖 줄을 가리키는 결과를 만든다 (위치를 못 찾는 경우 시험)</li>
 *   <li>SR_FAKE_FAIL: 검토 실패를 낸다</li>
 *   <li>SR_FAKE_SLOW: 2초 멈춘다 (시간 초과 시험)</li>
 * </ul>
 */
public final class FakeReviewer implements Reviewer {

    static final Pattern SQL_CONCAT =
            Pattern.compile("(?i)\"[^\"]*\\b(select|insert|update|delete)\\b[^\"]*\"\\s*\\+");
    static final Pattern SQL_EXEC_CONCAT = Pattern.compile("execute(Query|Update)?\\s*\\([^)]*\\+");
    static final Pattern CMD_CONCAT = Pattern.compile("\\.exec\\s*\\([^)]*\\+");
    static final Pattern HARDCODED_SECRET =
            Pattern.compile("(?i)(password|passwd|secret|api_?key)\\w*\\s*=\\s*\"[^\"]+\"");

    private final long slowMillis;

    public FakeReviewer() {
        this(2_000);
    }

    public FakeReviewer(long slowMillis) {
        this.slowMillis = slowMillis;
    }

    @Override
    public String name() {
        return "fake";
    }

    @Override
    public HunkReviewResponse review(HunkReviewRequest request) throws ReviewException, InterruptedException {
        Hunk hunk = request.hunk();
        List<ReviewFinding> findings = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        for (AddedLine a : hunk.addedLines()) {
            String code = a.code();
            if (code.contains("SR_FAKE_FAIL")) {
                throw new ReviewException("가짜 검토기 실패 (시험용 표시 SR_FAKE_FAIL)");
            }
            if (code.contains("SR_FAKE_SLOW")) {
                Thread.sleep(slowMillis);
            }
            boolean fp = code.contains("SR_FAKE_FP");

            if (code.contains("SR_FAKE_OUTSIDE")) {
                int outside = Math.max(1, hunk.newStart() - 3);
                add(findings, seen, hunk, "CWE-89", "HIGH", outside, "SQL 삽입 가능성 (근거가 Hunk 밖)",
                        Verdicts.TRUE_POSITIVE, 0.7,
                        "변경된 줄과 연결된 위험한 코드가 Hunk 밖에 있습니다.",
                        List.of(outside, a.line()), "Hunk 밖 코드를 함께 확인하세요.");
            }
            if (SQL_CONCAT.matcher(code).find() || SQL_EXEC_CONCAT.matcher(code).find()) {
                add(findings, seen, hunk, "CWE-89", "HIGH", a.line(), "SQL 삽입 가능성",
                        fp ? Verdicts.LIKELY_FALSE_POSITIVE : Verdicts.TRUE_POSITIVE, fp ? 0.6 : 0.9,
                        fp ? "이어 붙인 값이 상수라서 외부 입력이 SQL에 들어가지 않습니다."
                           : "외부에서 들어온 값이 SQL 문자열에 그대로 이어 붙습니다. 공격자가 쿼리를 바꿀 수 있습니다.",
                        List.of(a.line()),
                        "PreparedStatement의 ? 자리에 값을 바인딩하세요.");
            }
            if (CMD_CONCAT.matcher(code).find()) {
                add(findings, seen, hunk, "CWE-78", "HIGH", a.line(), "OS 명령 삽입 가능성",
                        fp ? Verdicts.LIKELY_FALSE_POSITIVE : Verdicts.TRUE_POSITIVE, 0.85,
                        "외부 값이 셸 명령 문자열에 이어 붙습니다. 공백이나 특수문자로 다른 명령을 끼워 넣을 수 있습니다.",
                        List.of(a.line()),
                        "명령과 인자를 배열로 나눠 ProcessBuilder에 넘기고, 입력값은 허용 목록으로 검사하세요.");
            }
            if (HARDCODED_SECRET.matcher(code).find()) {
                add(findings, seen, hunk, "CWE-798", "MEDIUM", a.line(), "비밀값이 코드에 들어 있음",
                        fp ? Verdicts.LIKELY_FALSE_POSITIVE : Verdicts.UNDECIDED, 0.5,
                        "실제 비밀번호인지 시험용 값인지 코드만으로는 판단할 수 없습니다.",
                        List.of(a.line()),
                        "진짜 비밀값이면 환경변수나 GitHub Secrets로 옮기세요.");
            }
        }
        return new HunkReviewResponse(hunk.id(), findings);
    }

    private static void add(List<ReviewFinding> out, Set<String> seen, Hunk hunk, String cwe, String severity,
                            int line, String title, String verdict, double confidence, String explanation,
                            List<Integer> evidence, String suggestion) {
        String id = hunk.id().substring(0, 12) + ":" + cwe + ":" + line;
        if (!seen.add(id)) {
            return;
        }
        out.add(new ReviewFinding(id, cwe, severity, line, line, title, verdict, confidence,
                "[가짜 판정] " + explanation, evidence, suggestion));
    }
}

package secureview.action.review;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import secureview.action.diff.AddedLine;
import secureview.action.diff.Hunk;

/**
 * 가짜 검토기. 외부 AI 없이 Action 전체 흐름을 시험하려고 만든 것으로, 정규식 몇 개로 흉내만 낸다.
 * 설명에는 항상 "[가짜 판정]"이 붙는다. 진짜 검토기도 같은 말투(초급 개발자 대상, 해요체)로 답해야 한다.
 *
 * <p>규칙
 * <ul>
 *   <li>SQL 문자열을 + 로 이어 붙임 → CWE-89 TRUE_POSITIVE. 모양이 단순하면 PreparedStatement로 고친 코드도 만든다</li>
 *   <li>exec(... + ...) → CWE-78 TRUE_POSITIVE. 모양이 단순하면 ProcessBuilder로 고친 코드도 만든다</li>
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

    /** String sql = "... = '" + name + "'"; */
    private static final Pattern SQL_ASSIGN = Pattern.compile(
            "^(\\s*)String\\s+(\\w+)\\s*=\\s*\"([^\"]*)\"\\s*\\+\\s*(\\w+)\\s*(?:\\+\\s*\"([^\"]*)\")?\\s*;.*$");
    /** return connection.createStatement().executeQuery(sql); */
    private static final String SQL_RUN = "^(\\s*)(return\\s+)?(\\w+)\\.createStatement\\(\\)\\.execute(Query|Update)\\(\\s*%s\\s*\\)\\s*;.*$";
    /** return Runtime.getRuntime().exec("zip archive.zip " + fileName); */
    private static final Pattern CMD_EXEC = Pattern.compile(
            "^(\\s*)(return\\s+)?Runtime\\.getRuntime\\(\\)\\.exec\\(\\s*\"([^\"]*)\"\\s*\\+\\s*(\\w+)\\s*\\)\\s*;.*$");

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
        String[] src = request.sourceCode() == null ? new String[0] : request.sourceCode().split("\r?\n", -1);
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
                        "이번에 바뀐 줄과 이어진 위험한 코드가 바뀐 부분 바깥에 있어요.",
                        List.of(outside, a.line()), "표시된 줄 주변 코드를 함께 확인해 주세요.", null);
            }
            if (SQL_CONCAT.matcher(code).find() || SQL_EXEC_CONCAT.matcher(code).find()) {
                if (fp) {
                    add(findings, seen, hunk, "CWE-89", "HIGH", a.line(), "SQL 삽입 가능성",
                            Verdicts.LIKELY_FALSE_POSITIVE, 0.6,
                            "이어 붙인 값이 바뀌지 않는 상수라서 바깥에서 들어온 값이 SQL에 섞이지 않아요.",
                            List.of(a.line()), "지금은 괜찮지만, 나중에 상수 대신 입력값을 넣게 되면 PreparedStatement로 바꿔 주세요.",
                            null);
                } else {
                    String importNote = request.sourceCode() != null
                            && !request.sourceCode().contains("import java.sql.PreparedStatement")
                            ? " 파일 위쪽에 `import java.sql.PreparedStatement;`도 추가해야 해요." : "";
                    add(findings, seen, hunk, "CWE-89", "HIGH", a.line(), "SQL 삽입 가능성",
                            Verdicts.TRUE_POSITIVE, 0.9,
                            "바깥에서 들어온 값을 SQL 문장에 그대로 이어 붙이고 있어요. 누군가 이름 대신 "
                                    + "`' OR '1'='1` 같은 값을 보내면 SQL 문장 자체가 바뀌어서, 다른 사람의 정보까지 "
                                    + "조회되거나 지워질 수 있어요.",
                            List.of(a.line()),
                            "SQL 문장에는 값이 들어갈 자리를 `?`로 비워 두고, 값은 PreparedStatement의 `setString` 같은 "
                                    + "메서드로 따로 넣어 주세요. 이렇게 하면 값이 SQL 명령으로 해석되지 않아요." + importNote,
                            sqlFix(src, a.line()));
                }
            }
            if (CMD_CONCAT.matcher(code).find()) {
                add(findings, seen, hunk, "CWE-78", "HIGH", a.line(), "OS 명령 삽입 가능성",
                        fp ? Verdicts.LIKELY_FALSE_POSITIVE : Verdicts.TRUE_POSITIVE, 0.85,
                        "바깥에서 들어온 값을 명령어 문자열에 이어 붙여 실행하고 있어요. 값에 공백이나 `-`로 시작하는 "
                                + "글자를 넣으면 명령에 원하지 않는 인자나 옵션이 끼어들고, 옵션에 따라서는 다른 프로그램까지 "
                                + "실행될 수 있어요.",
                        List.of(a.line()),
                        "명령과 인자를 하나씩 나눠서 `ProcessBuilder`에 넘기고, 값에는 허용한 글자(영문, 숫자, `.` `_` `-`)만 "
                                + "들어 있는지 먼저 검사하세요. 첫 글자가 `-`가 되지 않게 막으면 옵션으로 오해받지 않아요.",
                        fp ? null : cmdFix(src, a.line()));
            }
            if (HARDCODED_SECRET.matcher(code).find()) {
                add(findings, seen, hunk, "CWE-798", "MEDIUM", a.line(), "비밀값이 코드에 들어 있음",
                        fp ? Verdicts.LIKELY_FALSE_POSITIVE : Verdicts.UNDECIDED, 0.5,
                        "비밀번호처럼 보이는 값이 코드에 그대로 적혀 있어요. 실제 비밀번호인지 시험용 값인지는 코드만으로 "
                                + "알 수 없어요.",
                        List.of(a.line()),
                        "진짜 비밀값이면 코드에서 빼고 환경변수나 GitHub Secrets에 넣은 뒤 `System.getenv(...)`로 읽어 주세요.",
                        null);
            }
        }
        return new HunkReviewResponse(hunk.id(), findings);
    }

    /** String sql = "..." + x + "..."; 다음 줄 execute(sql) 이면 PreparedStatement로 바꾼 코드 */
    static CodeFix sqlFix(String[] src, int line) {
        if (line < 1 || line >= src.length) {
            return null;
        }
        Matcher m = SQL_ASSIGN.matcher(src[line - 1]);
        if (!m.matches()) {
            return null;
        }
        String indent = m.group(1);
        String sqlVar = m.group(2);
        String before = m.group(3);
        String value = m.group(4);
        String after = m.group(5) == null ? "" : m.group(5);
        if (before.endsWith("'")) {
            before = before.substring(0, before.length() - 1);
        }
        if (after.startsWith("'")) {
            after = after.substring(1);
        }
        Matcher run = Pattern.compile(String.format(SQL_RUN, Pattern.quote(sqlVar))).matcher(src[line]);
        if (!run.matches()) {
            return null;
        }
        String ret = run.group(2) == null ? "" : "return ";
        String conn = run.group(3);
        String method = "execute" + run.group(4);
        String code = indent + "PreparedStatement ps = " + conn + ".prepareStatement(\"" + before + "?" + after + "\");\n"
                + indent + "ps.setString(1, " + value + ");\n"
                + indent + ret + "ps." + method + "();";
        return new CodeFix(line, line + 1, code);
    }

    /** Runtime.getRuntime().exec("cmd args " + x); 이면 검사 + ProcessBuilder로 바꾼 코드 */
    static CodeFix cmdFix(String[] src, int line) {
        if (line < 1 || line > src.length) {
            return null;
        }
        Matcher m = CMD_EXEC.matcher(src[line - 1]);
        if (!m.matches()) {
            return null;
        }
        String indent = m.group(1);
        String ret = m.group(2) == null ? "" : "return ";
        String[] parts = m.group(3).trim().split("\\s+");
        String value = m.group(4);
        StringBuilder args = new StringBuilder();
        for (String p : parts) {
            if (!p.isEmpty()) {
                args.append('"').append(p).append("\", ");
            }
        }
        String code = indent + "if (!" + value + ".matches(\"[A-Za-z0-9._][A-Za-z0-9._-]*\")) {\n"
                + indent + "    throw new IllegalArgumentException(\"허용되지 않는 값입니다: \" + " + value + ");\n"
                + indent + "}\n"
                + indent + ret + "new ProcessBuilder(" + args + value + ").start();";
        return new CodeFix(line, line, code);
    }

    private static void add(List<ReviewFinding> out, Set<String> seen, Hunk hunk, String cwe, String severity,
                            int line, String title, String verdict, double confidence, String explanation,
                            List<Integer> evidence, String suggestion, CodeFix fix) {
        String id = hunk.id().substring(0, 12) + ":" + cwe + ":" + line;
        if (!seen.add(id)) {
            return;
        }
        out.add(new ReviewFinding(id, cwe, severity, line, line, title, verdict, confidence,
                "[가짜 판정] " + explanation, evidence, suggestion, fix));
    }
}

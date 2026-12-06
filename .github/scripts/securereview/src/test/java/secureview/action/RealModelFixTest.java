package secureview.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import secureview.action.review.CodeFix;
import secureview.action.review.ReviewFinding;
import secureview.action.review.Verdicts;

/**
 * 12/6 시험용 PR #11에서 진짜 모델(Groq gpt-oss-120b)이 준 수정안 모양을 그대로 재현한 테스트.
 * 모델은 함수를 맨 앞 칸부터 써서 보냈고, 한 Hunk 안에 서로 멀리 떨어진 고칠 곳이 3곳 있었다.
 */
class RealModelFixTest {

    private static final String[] SRC = {
            "public class MemberService {",                                                   // 1
            "    private final Connection connection;",                                       // 2
            "",                                                                                // 3
            "    // 1) 이메일로 회원 찾기",                                                       // 4
            "    public ResultSet findByEmail(String email) throws SQLException {",            // 5
            "        String sql = \"SELECT * FROM members WHERE email = '\" + email + \"'\";", // 6
            "        return connection.createStatement().executeQuery(sql);",                  // 7
            "    }",                                                                           // 8
            "",                                                                                // 9
            "    // 2) 아이디로 회원 찾기 (안전)",                                                // 10
            "    public ResultSet findById(long id) throws SQLException {",                    // 11
            "        PreparedStatement ps = connection.prepareStatement(\"SELECT 1\");",        // 12
            "        return ps.executeQuery();",                                               // 13
            "    }",                                                                           // 14
            "",                                                                                // 15
            "    // 3) 백업",                                                                    // 16
            "    public Process backup(String name) throws IOException {",                     // 17
            "        return Runtime.getRuntime().exec(\"tar -czf /backup/\" + name);",          // 18
            "    }",                                                                           // 19
            "}",                                                                               // 20
    };

    private static final String SOURCE = String.join("\n", SRC);

    /** 모델이 보낸 것처럼 함수 선언이 0칸, 몸통이 4칸 들여쓰기 */
    private static final CodeFix SQL_FIX = new CodeFix(5, 8, String.join("\n",
            "public ResultSet findByEmail(String email) throws SQLException {",
            "    PreparedStatement stmt = connection.prepareStatement(\"SELECT * FROM members WHERE email = ?\");",
            "    stmt.setString(1, email);",
            "    return stmt.executeQuery();",
            "}"));

    private static final CodeFix CMD_FIX = new CodeFix(17, 19, String.join("\n",
            "public Process backup(String name) throws IOException {",
            "    return new ProcessBuilder(\"tar\", \"-czf\", \"/backup/\" + name).start();",
            "}"));

    private static ReviewFinding finding(String id, String cwe, int line, CodeFix fix) {
        return new ReviewFinding(id, cwe, "HIGH", line, line, "t", Verdicts.TRUE_POSITIVE, 0.9, "e", List.of(line),
                "바꾸세요", fix);
    }

    @Test
    void 맨_앞_칸부터_쓴_수정안은_원래_들여쓰기에_맞추고_바뀌는_줄만_남긴다() {
        CodeFix t = SQL_FIX.trimmedAgainst(SRC);
        assertEquals(6, t.startLine(), "함수 선언 줄은 들여쓰기만 달랐으니 안 바뀐 줄로 잘라 낸다");
        assertEquals(7, t.endLine());
        assertEquals(String.join("\n",
                "        PreparedStatement stmt = connection.prepareStatement(\"SELECT * FROM members WHERE email = ?\");",
                "        stmt.setString(1, email);",
                "        return stmt.executeQuery();"), t.code());
    }

    @Test
    void 들여쓰기가_이미_맞으면_건드리지_않는다() {
        CodeFix ok = new CodeFix(18, 18, "        return new ProcessBuilder(\"tar\").start();");
        assertEquals(ok, ok.trimmedAgainst(SRC));
    }

    @Test
    void 멀리_떨어진_고칠_곳은_댓글을_나누고_한_번에_적용하기는_바뀌는_줄만_쓴다() {
        ReviewFinding sql = finding("a", "CWE-89", 7, SQL_FIX);
        ReviewFinding cmd = finding("b", "CWE-78", 18, CMD_FIX);

        List<List<ReviewFinding>> groups = CommentFormatter.groupByFix(List.of(cmd, sql), SOURCE);
        assertEquals(List.of(List.of(sql), List.of(cmd)), groups, "줄 순서대로 두 댓글로 나뉜다");

        int[] range = CommentFormatter.focusRange(groups.get(0), SOURCE, 1, 20);
        assertEquals(6, range[0]);
        assertEquals(7, range[1]);
        String body = CommentFormatter.hunkBody(groups.get(0), SOURCE, range[0], range[1], "sha", "MemberService.java", 1, 2);
        assertTrue(body.contains("(이 변경 덩어리의 댓글 1/2)"), body);
        String suggestion = body.substring(body.indexOf("```suggestion\n") + 14, body.indexOf("\n```", body.indexOf("```suggestion")));
        assertEquals(String.join("\n",
                "        PreparedStatement stmt = connection.prepareStatement(\"SELECT * FROM members WHERE email = ?\");",
                "        stmt.setString(1, email);",
                "        return stmt.executeQuery();"), suggestion);
        assertFalse(body.contains("findById"), "사이에 있는 안 바뀌는 함수는 적용하기에 들어가지 않는다");
    }

    @Test
    void 가까운_고칠_곳은_한_댓글에_둔다() {
        ReviewFinding a = finding("a", "CWE-89", 6, new CodeFix(6, 6, "        String sql = \"?\";"));
        ReviewFinding b = finding("b", "CWE-89", 7, new CodeFix(7, 7, "        return ps.executeQuery();"));
        assertEquals(1, CommentFormatter.groupByFix(List.of(a, b), SOURCE).size());
    }
}

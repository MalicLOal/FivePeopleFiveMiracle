package secureview.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import secureview.action.diff.DiffParser;
import secureview.action.diff.Hunk;
import secureview.action.review.CodeFix;
import secureview.action.review.ResultValidator;
import secureview.action.review.ReviewFinding;
import secureview.action.review.Verdicts;
import secureview.action.validation.FixChecker;

class CommentFormatterTest {

    private static final String[] SRC = {"a", "b", "c", "d", "e"};

    @Test
    void 고친_곳을_끼워_넣고_나머지_줄은_그대로_둔다() {
        String s = CommentFormatter.buildSuggestion(SRC, 2, 5, List.of(
                new CodeFix(4, 5, "D"), new CodeFix(2, 2, "B1\nB2")));
        assertEquals("B1\nB2\nc\nD", s);
    }

    @Test
    void 버튼으로_적용할_수_없는_경우는_null() {
        assertNull(CommentFormatter.buildSuggestion(SRC, 2, 4, List.of()), "고친 코드 없음");
        assertNull(CommentFormatter.buildSuggestion(SRC, 2, 4, List.of(new CodeFix(1, 2, "x"))), "범위 밖까지 고침");
        assertNull(CommentFormatter.buildSuggestion(SRC, 1, 5, List.of(
                new CodeFix(2, 3, "x"), new CodeFix(3, 4, "y"))), "고친 곳끼리 겹침");
        String[] longSrc = new String[CommentFormatter.MAX_SUGGESTION_LINES + 1];
        java.util.Arrays.fill(longSrc, "x");
        assertNull(CommentFormatter.buildSuggestion(longSrc, 1, longSrc.length, List.of(new CodeFix(1, 1, "y"))), "범위가 너무 김");
    }

    @Test
    void 고친_코드가_없으면_직접_고치라고_안내하고_suggestion은_넣지_않는다() {
        ReviewFinding f = new ReviewFinding("id1", "CWE-89", "HIGH", 2, 2, "SQL 삽입 가능성", Verdicts.TRUE_POSITIVE,
                0.9, "설명", List.of(2), "방향", null);
        String body = CommentFormatter.hunkBody(List.of(f), String.join("\n", SRC), 1, 3, "sha");
        assertTrue(body.contains("고친 코드는 자동으로 만들지 못했어요"), body);
        assertTrue(body.contains("! 2 │ b    ◀ 여기"), "고친 코드가 없어도 문제 줄을 앞뒤 코드와 함께 보여 준다: " + body);
        assertFalse(body.contains("```suggestion"), body);
        assertTrue(body.contains("<!-- securereview-id: id1@sha -->"), body);
    }

    @Test
    void 요약은_고친_코드가_실제로_있는_곳에만_바꿀_코드가_있다고_말한다() {
        Hunk hunk = new DiffParser().parse(
                "diff --git a/A.java b/A.java\n+++ b/A.java\n@@ -0,0 +1,3 @@\n+a\n+b\n+c\n").get(0).hunks().get(0);
        ReviewReport r = new ReviewReport();
        r.totalHunks = 1;
        r.reviewedHunks = 1;
        for (int line = 1; line <= 3; line++) {
            r.inline.add(new ResultValidator.Placed(hunk, new ReviewFinding("id" + line, "CWE-89", "HIGH", line, line,
                    "SQL", Verdicts.TRUE_POSITIVE, 0.9, "설명", List.of(line), "방향",
                    line == 2 ? null : new CodeFix(line, line, "x"))));
        }
        r.fixChecks.put("id3", new FixChecker.Check(FixChecker.Status.FAILED, "대상 경고 잔존"));

        String[] lines = CommentFormatter.summary(r, "abcdef1234").split("\n");
        String has = "바꿀 코드가 있어요";
        assertTrue(lineWith(lines, " 1번 줄").contains(has));
        assertFalse(lineWith(lines, " 2번 줄").contains(has), "AI가 고친 코드를 만들지 못함");
        assertFalse(lineWith(lines, " 3번 줄").contains(has), "자동 검사를 통과하지 못해 코드를 숨김");
        assertTrue(String.join("\n", lines).contains("2곳은 고친 코드 없이 설명만"));
    }

    private static String lineWith(String[] lines, String part) {
        return java.util.Arrays.stream(lines).filter(l -> l.contains(part)).findFirst().orElseThrow();
    }

    @Test
    void 결과가_여럿이면_줄_순서로_번호를_매기고_표시도_각각_남긴다() {
        ReviewFinding late = new ReviewFinding("b", "CWE-78", "HIGH", 4, 4, "명령", Verdicts.TRUE_POSITIVE, 0.8,
                "e", List.of(4), "s", new CodeFix(4, 4, "D"));
        ReviewFinding early = new ReviewFinding("a", "CWE-89", "MEDIUM", 2, 2, "SQL", Verdicts.TRUE_POSITIVE, 0.8,
                "e", List.of(2), "s", new CodeFix(2, 2, "B"));
        String body = CommentFormatter.hunkBody(List.of(late, early), String.join("\n", SRC), 2, 4, "sha");

        assertTrue(body.startsWith("### 🔒 SecuReview · 이 변경에서 고칠 곳 2곳"), body);
        assertTrue(body.indexOf("#### 1️⃣ 2번 줄 · SQL") >= 0 && body.indexOf("#### 1️⃣ 2번 줄 · SQL") < body.indexOf("#### 2️⃣ 4번 줄 · 명령"), body);
        assertTrue(body.contains("1. 2번 줄 · SQL · 🟠 보통\n2. 4번 줄 · 명령"), "2건 이상이면 맨 위에 짧은 목록: " + body);
        assertTrue(body.contains("🟠 보통"), body);
        assertTrue(body.contains("```suggestion\nB\nc\nD\n```"), body);
        assertTrue(body.contains("securereview-id: a@sha") && body.contains("securereview-id: b@sha"), body);
    }

    @Test
    void 함수_전체를_다시_쓴_수정안은_바뀌는_줄만_남긴다() {
        String[] src = {"void f() {", "  int a = 1;", "  run(a + x);", "  return;", "}"};
        CodeFix whole = new CodeFix(1, 5, "void f() {\n  int a = 1;\n  runSafe(a, x);\n  check(x);\n  return;\n}");
        CodeFix t = whole.trimmedAgainst(src);
        assertEquals(new CodeFix(3, 3, "  runSafe(a, x);\n  check(x);"), t);

        assertNull(new CodeFix(1, 2, "void f() {\n  int a = 1;   ").trimmedAgainst(src), "줄 끝 공백만 다르면 바뀌는 것이 없다");
        CodeFix insert = new CodeFix(2, 3, "  int a = 1;\n  guard(x);\n  run(a + x);").trimmedAgainst(src);
        assertEquals(new CodeFix(3, 2, "  guard(x);"), insert, "넣기만 하는 수정은 넣을 자리 앞에 넣기로 바뀐다");
        assertTrue(insert.isInsertion());
    }

    @Test
    void Hunk_댓글은_바꿀_코드를_먼저_보여_주고_이유는_그_뒤에_둔다() {
        ReviewFinding f = new ReviewFinding("a", "CWE-89", "HIGH", 2, 2, "SQL 삽입", Verdicts.TRUE_POSITIVE, 0.9,
                "값이 SQL에 그대로 들어가요", List.of(2), "PreparedStatement로 바꾸세요", new CodeFix(2, 2, "B"));
        String body = CommentFormatter.hunkBody(List.of(f), String.join("\n", SRC), 2, 4, "sha", "src/A.java");

        int how = body.indexOf("**👉 이렇게 바꾸세요:** PreparedStatement로 바꾸세요");
        int code = body.indexOf("```diff");
        int why = body.indexOf("**🧐 왜 바꿔야 하나요?** 값이 SQL에 그대로 들어가요");
        assertTrue(how > 0 && code > how && why > code, "바꾸는 방법 → 바꿀 코드 → 이유 순서: " + body);
        assertTrue(body.contains("AI가 만든 코드예요. 아직 빌드로 확인하지 않았으니"), body);
        assertFalse(body.contains("처음 보는 용어"), "용어 풀이·공부거리는 PR 요약으로 옮겼다: " + body);
    }

    @Test
    void 고치는_방법이_없으면_취약점별_기본_안내를_쓴다() {
        ReviewFinding f = new ReviewFinding("a", "CWE-78", "HIGH", 2, 2, "명령", Verdicts.TRUE_POSITIVE, 0.9,
                "e", List.of(2), null, null);
        String body = CommentFormatter.hunkBody(List.of(f), String.join("\n", SRC), 2, 4, "sha");
        assertTrue(body.contains("👉 이렇게 바꾸세요:** 명령을 문자열 하나로 만들지 말고, `ProcessBuilder`"), body);
    }

    @Test
    void 코드_안에_백틱이_있으면_더_긴_울타리를_쓴다() {
        ReviewFinding f = new ReviewFinding("a", "CWE-79", "LOW", 1, 1, "t", Verdicts.TRUE_POSITIVE, 0.5,
                "e", List.of(1), "s", new CodeFix(1, 1, "String md = \"```\";"));
        String body = CommentFormatter.hunkBody(List.of(f), "x", 1, 1, "sha");
        assertTrue(body.contains("````suggestion\nString md = \"```\";\n````"), body);
    }

    @Test
    void 새로_넣기만_하는_코드는_들어갈_자리의_앞뒤_3줄과_함께_보여_준다() {
        String[] src = {"l1", "l2", "l3", "l4", "l5", "l6", "l7", "l8"};
        // 4번 줄과 5번 줄 사이에 두 줄 넣기
        String diff = CommentFormatter.fixDiff(src, new CodeFix(5, 4, "new1\nnew2"), "`A.java` ");

        assertTrue(diff.contains("📍 `A.java` 4번 줄과 5번 줄 사이에 새로 추가"), diff);
        assertTrue(diff.contains("  2 │ l2\n  3 │ l3\n  4 │ l4\n+   │ new1\n+   │ new2\n  5 │ l5\n  6 │ l6\n  7 │ l7\n"), diff);
        assertFalse(diff.contains("\n- "), "지우는 줄은 없다: " + diff);
        assertFalse(diff.contains("l1"), "앞뒤 3줄까지만: " + diff);
    }

    @Test
    void 새로_넣기만_하는_코드도_한_번에_적용하기를_만든다() {
        String[] src = {"a", "b", "c"};
        assertEquals("a\nb\nX\nc", CommentFormatter.buildSuggestion(src, 1, 3, List.of(new CodeFix(3, 2, "X"))));
        assertTrue(new CodeFix(4, 3, "끝에 추가").fitsIn(3));
        assertFalse(new CodeFix(5, 4, "범위 밖").fitsIn(3));
    }
}

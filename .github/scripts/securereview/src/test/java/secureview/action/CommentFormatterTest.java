package secureview.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import secureview.action.review.CodeFix;
import secureview.action.review.ReviewFinding;
import secureview.action.review.Verdicts;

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
    void 결과가_여럿이면_줄_순서로_번호를_매기고_표시도_각각_남긴다() {
        ReviewFinding late = new ReviewFinding("b", "CWE-78", "HIGH", 4, 4, "명령", Verdicts.TRUE_POSITIVE, 0.8,
                "e", List.of(4), "s", new CodeFix(4, 4, "D"));
        ReviewFinding early = new ReviewFinding("a", "CWE-89", "MEDIUM", 2, 2, "SQL", Verdicts.TRUE_POSITIVE, 0.8,
                "e", List.of(2), "s", new CodeFix(2, 2, "B"));
        String body = CommentFormatter.hunkBody(List.of(late, early), String.join("\n", SRC), 2, 4, "sha");

        assertTrue(body.startsWith("## 🔒 SecuReview · 보안 문제 2건"), body);
        assertTrue(body.indexOf("### 1️⃣ SQL · 2번 줄") >= 0 && body.indexOf("### 1️⃣ SQL · 2번 줄") < body.indexOf("### 2️⃣ 명령 · 4번 줄"), body);
        assertTrue(body.contains("| 1 | SQL | 2번 줄 |"), "2건 이상이면 맨 위에 목록: " + body);
        assertTrue(body.contains("🟠 보통"), body);
        assertTrue(body.contains("```suggestion\nB\nc\nD\n```"), body);
        assertTrue(body.contains("securereview-id: a@sha") && body.contains("securereview-id: b@sha"), body);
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

package secureview.action.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import secureview.action.CommentFormatter;
import secureview.action.review.CodeFix;
import secureview.action.review.ReviewFinding;
import secureview.action.review.Verdicts;
import secureview.action.validation.SuggestionValidator.Warning;

/** 채무진 님의 검증 부품(SuggestionValidator, WarningSnapshot, AdoptionMetrics)을 Action에 연결한 부분 */
class ValidationWiringTest {

    private static final String SRC = String.join("\n",
            "public class Dao {",
            "    public Object find(String name) throws Exception {",
            "        String sql = \"SELECT * FROM t WHERE n = '\" + name + \"'\";",
            "        return conn.createStatement().executeQuery(sql);",
            "    }",
            "}");

    private static final CodeFix GOOD = new CodeFix(3, 4, String.join("\n",
            "        var ps = conn.prepareStatement(\"SELECT * FROM t WHERE n = ?\");",
            "        ps.setString(1, name);",
            "        return ps.executeQuery();"));

    /** 고친 척하지만 여전히 문자열을 이어 붙이는 수정안 */
    private static final CodeFix STILL_BAD = new CodeFix(3, 4, String.join("\n",
            "        String sql = \"SELECT * FROM t WHERE n = '\" + name.trim() + \"'\";",
            "        return conn.createStatement().executeQuery(sql);"));

    private static final CodeFix BROKEN = new CodeFix(3, 4, "        return conn.prepareStatement(\"x\"");

    /** Semgrep 흉내: 문자열을 '+'로 이어 붙인 SQL 줄과 Runtime.exec 줄에 경고를 낸다 */
    private static final FixChecker.Scanner FAKE_SEMGREP = (path, source) -> {
        List<SemgrepAnalyzer.Hit> hits = new ArrayList<>();
        String[] lines = source.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String rule = lines[i].contains("SELECT") && lines[i].contains("\" +") ? "sqli"
                    : lines[i].contains("Runtime.getRuntime().exec") ? "cmdi" : null;
            if (rule != null) {
                hits.add(new SemgrepAnalyzer.Hit(new Warning(rule, SemgrepAnalyzer.fingerprint(rule, lines[i])), i + 1));
            }
        }
        return hits;
    };

    private static ReviewFinding finding(CodeFix fix) {
        return new ReviewFinding("f1", "CWE-89", "HIGH", 4, 4, "SQL", Verdicts.TRUE_POSITIVE, 0.9, "이유",
                List.of(3), "PreparedStatement로", fix);
    }

    @Test
    void 경고가_사라지는_수정안은_통과() {
        FixChecker.Check c = new FixChecker(FAKE_SEMGREP).check("src/Dao.java", SRC, finding(GOOD));
        assertEquals(FixChecker.Status.PASSED, c.status(), c.reason());
    }

    @Test
    void 경고가_남는_수정안과_문법이_깨진_수정안은_실패() {
        FixChecker checker = new FixChecker(FAKE_SEMGREP);
        FixChecker.Check still = checker.check("src/Dao.java", SRC, finding(STILL_BAD));
        assertEquals(FixChecker.Status.FAILED, still.status(), "코드만 살짝 바꾼 같은 취약점은 '새 경고'로 잡힌다");
        FixChecker.Check broken = checker.check("src/Dao.java", SRC, finding(BROKEN));
        assertEquals(FixChecker.Status.FAILED, broken.status());
        assertTrue(broken.reason().contains("구문 오류"), broken.reason());
    }

    @Test
    void 새_경고를_만드는_수정안은_실패() {
        CodeFix sneaky = new CodeFix(3, 4, String.join("\n",
                "        var ps = conn.prepareStatement(\"SELECT * FROM t WHERE n = ?\");",
                "        Runtime.getRuntime().exec(name);",
                "        return ps.executeQuery();"));
        FixChecker.Check c = new FixChecker(FAKE_SEMGREP).check("src/Dao.java", SRC, finding(sneaky));
        assertEquals(FixChecker.Status.FAILED, c.status());
        assertEquals("새 경고 발생", c.reason());
    }

    @Test
    void 분석기가_없거나_수정안이_없으면_검사하지_않는다() {
        assertEquals(FixChecker.Status.NOT_CHECKED,
                new FixChecker(null).check("src/Dao.java", SRC, finding(GOOD)).status());
        assertEquals(FixChecker.Status.NOT_CHECKED,
                new FixChecker(FAKE_SEMGREP).check("src/Dao.java", SRC, finding(null)).status());
    }

    @Test
    void 원래_파일이_Java_21_문법이면_수정안을_문법_탓으로_숨기지_않는다() {
        String src21 = SRC.replace("public class Dao {", "public class Dao { int k(Object o) { return switch (o) { case String s -> 1; default -> 0; }; }");
        FixChecker checker = new FixChecker(FAKE_SEMGREP);
        assertEquals(FixChecker.Status.NOT_CHECKED, checker.check("src/Dao.java", src21, finding(GOOD)).status());
        assertEquals(FixChecker.Status.FAILED, checker.check("src/Dao.java", src21, finding(STILL_BAD)).status(),
                "문법은 못 봐도 Semgrep 재검사는 한다");
    }

    @Test
    void 분석기가_오류나면_실패가_아니라_검사_안_함() {
        FixChecker.Check c = new FixChecker((p, s) -> {
            throw new IOException("Semgrep 실패");
        }).check("src/Dao.java", SRC, finding(GOOD));
        assertEquals(FixChecker.Status.NOT_CHECKED, c.status());
    }

    @Test
    void 댓글에_통과는_체크_표시_실패는_코드를_숨긴_이유() {
        String passed = CommentFormatter.hunkBody(List.of(finding(GOOD)), SRC, 3, 4, "sha", "src/Dao.java", 1, 1,
                Map.of("f1", new FixChecker.Check(FixChecker.Status.PASSED, "사전 검증 통과")));
        assertTrue(passed.contains("✅ **자동 검사 통과**"), passed);
        assertFalse(passed.contains("아직 빌드로 확인하지 않았으니"), passed);

        String hidden = CommentFormatter.hunkBody(List.of(finding(null)), SRC, 4, 4, "sha", "src/Dao.java", 1, 1,
                Map.of("f1", new FixChecker.Check(FixChecker.Status.FAILED, "대상 경고 잔존")));
        assertTrue(hidden.contains("🚫 AI가 고친 코드를 만들었지만 자동 검사"), hidden);
        assertTrue(hidden.contains("(대상 경고 잔존)"), hidden);
        assertFalse(hidden.contains("```suggestion"), hidden);
    }

    @Test
    void Semgrep_JSON을_읽고_줄이_밀려도_같은_경고로_본다() throws Exception {
        String json = "{\"results\":[{\"check_id\":\"home.runner.rules.secureview-java-sqli\","
                + "\"start\":{\"line\":3},\"end\":{\"line\":3},\"extra\":{\"lines\":\"requires login\"}}],\"errors\":[]}";
        List<SemgrepAnalyzer.Hit> hits = SemgrepAnalyzer.parse(json, SRC);
        assertEquals(1, hits.size());
        assertEquals("secureview-java-sqli", hits.get(0).warning().rule());
        assertEquals(3, hits.get(0).line());

        String shifted = "// 위에 한 줄 추가\n" + SRC;
        String json2 = json.replace("\"line\":3", "\"line\":4");
        assertEquals(hits.get(0).warning(), SemgrepAnalyzer.parse(json2, shifted).get(0).warning(),
                "줄 번호가 아니라 규칙+코드로 식별한다");
    }

    @Test
    void Semgrep_오류가_있으면_예외() {
        assertThrows(IOException.class,
                () -> SemgrepAnalyzer.parse("{\"results\":[],\"errors\":[{\"message\":\"x\"}]}", SRC));
    }

    @Test
    void 반영률_기록은_댓글_속_숨은_표시로_오고_간다() {
        Set<Warning> proposed = Set.of(AdoptionTracker.warning("src/A.java", "CWE-89", "a + b"),
                AdoptionTracker.warning("src/B.java", "CWE-78", "exec(x)"));
        String marker = AdoptionTracker.marker("pr-7", "aaaaaaa1", proposed);
        assertTrue(marker.startsWith("<!-- securereview-proposed:"), marker);
        WarningSnapshot back = AdoptionTracker.read("## 요약\n...\n" + marker + "\n<!-- securereview-status -->")
                .orElseThrow();
        assertEquals(proposed, back.warnings());
        assertEquals("aaaaaaa1", back.commit());
        assertTrue(AdoptionTracker.read("표시 없음").isEmpty());
        assertTrue(AdoptionTracker.read(AdoptionTracker.MARKER_PREFIX + "AAAA -->").isEmpty(), "깨진 값은 무시");
    }

    @Test
    void 다음_커밋과_비교해_고친_곳_남은_곳_확인못한_곳을_센다() {
        Warning a = AdoptionTracker.warning("src/A.java", "CWE-89", "a + b");
        Warning a2 = AdoptionTracker.warning("src/A.java", "CWE-89", "c + d");
        Warning b = AdoptionTracker.warning("src/B.java", "CWE-78", "exec(x)");
        Warning gone = AdoptionTracker.warning("src/Gone.java", "CWE-22", "open(p)");
        WarningSnapshot prev = new WarningSnapshot("pr-7", "aaaaaaa1", Set.of(a, a2, b, gone));

        AdoptionTracker.Outcome o = AdoptionTracker.compare(prev, "pr-7", "bbbbbbb2", Set.of(b),
                Set.of("src/A.java", "src/B.java")).orElseThrow();
        assertEquals(2, o.resolved());
        assertEquals(1, o.remaining());
        assertEquals(1, o.unknown(), "이번 PR에서 빠진 파일은 확인 못 함");
        assertEquals(66.7, o.rate(), 0.1);

        assertTrue(AdoptionTracker.compare(prev, "pr-7", "aaaaaaa1", Set.of(), Set.of()).isEmpty(), "같은 커밋");
        assertTrue(AdoptionTracker.compare(prev, "pr-8", "bbbbbbb2", Set.of(), Set.of()).isEmpty(), "다른 PR");

        Optional<AdoptionTracker.Outcome> again =
                AdoptionTracker.readOutcome("x " + AdoptionTracker.outcomeMarker(o) + " y");
        assertEquals(Optional.of(o), again);
    }
}

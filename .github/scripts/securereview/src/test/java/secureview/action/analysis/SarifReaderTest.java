package secureview.action.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import secureview.action.diff.AddedLine;
import secureview.action.diff.Hunk;

/** 여러 도구의 SARIF 모양을 읽어 형식 A에 필요한 값(CWE, 심각도, 경로, 줄)을 뽑는지 확인한다. */
class SarifReaderTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final SarifReader reader = new SarifReader(Path.of("/home/runner/work/app/app"));

    @Test
    void Semgrep_SARIF_데모_파일을_읽는다() throws Exception {
        SarifReader.Result r = new SarifReader(Path.of("demo/head")).read(Path.of("demo/semgrep.sarif"));

        assertEquals(List.of("Semgrep OSS"), r.tools());
        assertEquals(2, r.findings().size());
        StaticFinding exec = r.findings().stream().filter(f -> f.cwe().equals("CWE-78")).findFirst().orElseThrow();
        assertEquals("src/main/java/example/CommandRunner.java", exec.path());
        assertEquals(12, exec.line());
        assertEquals("HIGH", exec.severity(), "security-severity 9.0");
        assertEquals("운영체제 명령어 삽입 (Command Injection)", exec.title(), "'Semgrep Finding: …' 대신 쉬운 이름");
        assertTrue(exec.message().contains("명령"));

        StaticFinding sql = r.findings().stream().filter(f -> f.cwe().equals("CWE-89")).findFirst().orElseThrow();
        assertEquals("src/main/java/example/UserDao.java", sql.path());
        assertEquals(35, sql.line());
    }

    @Test
    void CodeQL_모양의_CWE_태그와_절대_경로를_읽는다() throws Exception {
        String sarif = """
                {"version":"2.1.0","runs":[{"tool":{"driver":{"name":"CodeQL","rules":[
                  {"id":"java/sql-injection","shortDescription":{"text":"Query built from user-controlled sources"},
                   "properties":{"tags":["security","external/cwe/cwe-089"],"security-severity":"8.8"}}]}},
                 "results":[{"ruleId":"java/sql-injection","ruleIndex":0,"level":"error","message":{"text":"bad"},
                   "locations":[{"physicalLocation":{"artifactLocation":{"uri":"file:///home/runner/work/app/app/src/A.java"},
                                 "region":{"startLine":7}}}]}]}]}
                """;
        SarifReader.Result r = reader.parse(JSON.readTree(sarif));

        StaticFinding f = r.findings().get(0);
        assertEquals("CWE-89", f.cwe(), "cwe-089 → CWE-89 (앞의 0 제거)");
        assertEquals("src/A.java", f.path());
        assertEquals(7, f.line());
        assertEquals("HIGH", f.severity());
        assertEquals("Query built from user-controlled sources", f.title(), "도구가 준 설명이 있으면 그대로");
    }

    @Test
    void CWE가_없는_경고는_버리고_수를_센다() throws Exception {
        String sarif = """
                {"runs":[{"tool":{"driver":{"name":"PMD","rules":[{"id":"UnusedVariable"}]}},
                  "results":[{"ruleId":"UnusedVariable","level":"note","message":{"text":"x"},
                    "locations":[{"physicalLocation":{"artifactLocation":{"uri":"src/A.java"},"region":{"startLine":3}}}]}]}]}
                """;
        SarifReader.Result r = reader.parse(JSON.readTree(sarif));
        assertTrue(r.findings().isEmpty());
        assertEquals(1, r.withoutCwe());
    }

    @Test
    void 심각도는_숫자_점수가_먼저고_없으면_level() throws Exception {
        assertEquals("LOW", SarifReader.severity(JSON.readTree("{\"properties\":{\"security-severity\":\"3.1\"}}"),
                JSON.readTree("{\"level\":\"error\"}")));
        assertEquals("MEDIUM", SarifReader.severity(JSON.missingNode(), JSON.readTree("{\"level\":\"warning\"}")));
        assertEquals("HIGH", SarifReader.severity(JSON.readTree("{\"defaultConfiguration\":{\"level\":\"error\"}}"),
                JSON.readTree("{}")));
    }

    @Test
    void 같은_경고는_재실행해도_같은_id_다른_줄은_다른_id() throws Exception {
        String tpl = """
                {"runs":[{"tool":{"driver":{"name":"Semgrep OSS","rules":[{"id":"r","properties":{"tags":["CWE-22: x"]}}]}},
                  "results":[{"ruleId":"r","message":{"text":"m"},
                    "locations":[{"physicalLocation":{"artifactLocation":{"uri":"src/A.java"},"region":{"startLine":%d}}}]}]}]}
                """;
        String a = reader.parse(JSON.readTree(tpl.formatted(5))).findings().get(0).findingId();
        String again = reader.parse(JSON.readTree(tpl.formatted(5))).findings().get(0).findingId();
        String other = reader.parse(JSON.readTree(tpl.formatted(6))).findings().get(0).findingId();
        assertEquals(a, again);
        assertNotEquals(a, other);
        assertTrue(a.startsWith("sarif-"));
    }

    @Test
    void Hunk에는_추가된_줄에_걸린_경고만_붙는다() {
        StaticFinding added = finding("src/A.java", 12);
        StaticFinding context = finding("src/A.java", 10);   // Hunk 범위 안이지만 원래 있던 줄
        StaticFinding otherFile = finding("src/B.java", 12);
        StaticFindings all = new StaticFindings(true, List.of(context, added, otherFile), List.of("Semgrep OSS"), 0, null);
        Hunk hunk = new Hunk("h", "src/A.java", "@@ -9,3 +9,5 @@", 9, 3, 9, 5,
                List.of(new AddedLine(11, "a"), new AddedLine(12, "b")), 0, "...");

        assertEquals(List.of(added), all.forHunk(hunk));
    }

    @Test
    void SARIF_파일이_없으면_이유를_남긴다() {
        StaticFindings missing = StaticFindings.load("/nope/semgrep.sarif", Path.of("."));
        assertFalse(missing.available());
        assertTrue(missing.problem().contains("찾지 못했어요"));
        assertFalse(StaticFindings.load("", Path.of(".")).available());
        assertTrue(StaticFindings.load("demo/semgrep.sarif", Path.of("demo/head")).available());
    }

    private static StaticFinding finding(String path, int line) {
        return new StaticFinding("id-" + path + line, "Semgrep OSS", "r", "CWE-89", "HIGH", "t", "m", path, line);
    }
}

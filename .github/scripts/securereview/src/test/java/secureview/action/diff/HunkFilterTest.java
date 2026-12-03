package secureview.action.diff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class HunkFilterTest {

    private static Hunk hunk(String path, int start, String... added) {
        List<AddedLine> lines = new ArrayList<>();
        for (int i = 0; i < added.length; i++) {
            lines.add(new AddedLine(start + i, added[i]));
        }
        String patch = String.join("\n", added);
        return new Hunk(DiffParser.sha256(path + start + patch), path, "@@ -" + start + " +" + start + " @@",
                start, 1, start, added.length, lines, 0, patch);
    }

    private static FileDiff file(String path, Hunk... hunks) {
        return new FileDiff(path, false, false, false, List.of(hunks));
    }

    private static String reasonOf(HunkFilter.Result r, String path) {
        return r.skipped().stream().filter(s -> s.filePath().equals(path)).findFirst().orElseThrow().reason();
    }

    @Test
    void Java가_아닌_파일_삭제된_파일_생성된_파일은_건너뛴다() {
        List<FileDiff> files = List.of(
                file("README.md", hunk("README.md", 1, "hello")),
                new FileDiff("Old.java", false, true, false, List.of()),
                file("build/generated/X.java", hunk("build/generated/X.java", 1, "int x;")),
                file("src/Ok.java", hunk("src/Ok.java", 1, "int y = 1;")));
        HunkFilter.Result r = new HunkFilter(HunkFilter.Limits.defaults()).filter(files);

        assertEquals(1, r.selected().size());
        assertEquals("src/Ok.java", r.selected().get(0).filePath());
        assertTrue(reasonOf(r, "README.md").contains("Java"));
        assertEquals("삭제된 파일", reasonOf(r, "Old.java"));
        assertEquals("빌드·생성된 파일", reasonOf(r, "build/generated/X.java"));
    }

    @Test
    void SecuReview_자기_폴더는_건너뛴다() {
        String demo = ".github/scripts/securereview/demo/head/src/main/java/example/UserDao.java";
        HunkFilter.Result r = new HunkFilter(HunkFilter.Limits.defaults())
                .filter(List.of(file(demo, hunk(demo, 1, "String sql = \"a\" + x;"))));

        assertTrue(r.selected().isEmpty());
        assertEquals("SecuReview 자기 코드·데모 예제", reasonOf(r, demo));
    }

    @Test
    void 삭제만_있거나_주석만_바뀐_Hunk는_건너뛴다() {
        Hunk deletion = new Hunk("d", "A.java", "@@ -1 +0,0 @@", 1, 1, 0, 0, List.of(), 1, "-x");
        Hunk comment = hunk("A.java", 5, "// 설명 고침", "   * javadoc", "");
        Hunk code = hunk("A.java", 9, "foo(); // 끝에 주석이 있어도 코드 줄");
        HunkFilter.Result r = new HunkFilter(HunkFilter.Limits.defaults()).filter(List.of(file("A.java", deletion, comment, code)));

        assertEquals(List.of(code), r.selected());
        assertEquals(List.of("삭제만 있는 변경", "주석·빈 줄만 바뀜"),
                r.skipped().stream().map(HunkFilter.Skipped::reason).toList());
    }

    @Test
    void 한도를_넘는_Hunk와_파일은_건너뛴다() {
        HunkFilter.Limits limits = new HunkFilter.Limits(2, 3, 20);
        List<FileDiff> files = List.of(
                file("A.java", hunk("A.java", 1, "a1();"), hunk("A.java", 10, "a2();")),
                file("B.java", hunk("B.java", 1, "b1();"), hunk("B.java", 10, "b2();")),
                file("C.java", hunk("C.java", 1, "c1();")),
                file("Big.java", hunk("Big.java", 1, "x".repeat(30))));
        HunkFilter.Result r = new HunkFilter(limits).filter(files);

        assertEquals(3, r.selected().size());
        List<String> reasons = r.skipped().stream().map(HunkFilter.Skipped::reason).toList();
        assertTrue(reasons.contains("Hunk 수 한도(3개) 초과"), reasons.toString());
        assertTrue(reasons.contains("파일 수 한도(2개) 초과"), reasons.toString());
        assertTrue(reasons.stream().anyMatch(s -> s.startsWith("Hunk가 너무 큼")), reasons.toString());
    }
}

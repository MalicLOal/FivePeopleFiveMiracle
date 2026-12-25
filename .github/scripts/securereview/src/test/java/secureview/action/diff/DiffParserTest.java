package secureview.action.diff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DiffParserTest {

    private final DiffParser parser = new DiffParser();

    private static final String MODIFIED = String.join("\n",
            "diff --git a/src/A.java b/src/A.java",
            "index 111..222 100644",
            "--- a/src/A.java",
            "+++ b/src/A.java",
            "@@ -3,5 +3,6 @@ class A {",
            " line3",
            "-old4",
            "+new4",
            "+new5",
            " line5",
            " line6",
            "@@ -20,3 +21,2 @@ void f() {",
            " line20",
            "-gone21",
            " line22",
            "");

    @Test
    void 추가된_줄의_새_줄번호를_정확히_계산한다() {
        List<FileDiff> files = parser.parse(MODIFIED);
        assertEquals(1, files.size());
        FileDiff f = files.get(0);
        assertEquals("src/A.java", f.path());
        assertEquals(2, f.hunks().size());

        Hunk h = f.hunks().get(0);
        assertEquals(3, h.newStart());
        assertEquals(6, h.newCount());
        assertEquals(List.of(new AddedLine(4, "new4"), new AddedLine(5, "new5")), h.addedLines());
        assertEquals(1, h.removedCount());
        assertTrue(h.isAddedLine(5));
        assertFalse(h.isAddedLine(6), "문맥 줄은 추가된 줄이 아니다");
    }

    @Test
    void 삭제만_있는_Hunk를_알아본다() {
        Hunk h = parser.parse(MODIFIED).get(0).hunks().get(1);
        assertTrue(h.deletionOnly());
        assertEquals(1, h.removedCount());
    }

    @Test
    void 새_파일과_삭제된_파일과_이진_파일() {
        String diff = String.join("\n",
                "diff --git a/N.java b/N.java",
                "new file mode 100644",
                "--- /dev/null",
                "+++ b/N.java",
                "@@ -0,0 +1,2 @@",
                "+class N {",
                "+}",
                "diff --git a/D.java b/D.java",
                "deleted file mode 100644",
                "--- a/D.java",
                "+++ /dev/null",
                "@@ -1 +0,0 @@",
                "-class D {}",
                "diff --git a/img.png b/img.png",
                "Binary files a/img.png and b/img.png differ");
        List<FileDiff> files = parser.parse(diff);
        assertEquals(3, files.size());

        assertTrue(files.get(0).newFile());
        assertEquals(List.of(new AddedLine(1, "class N {"), new AddedLine(2, "}")), files.get(0).hunks().get(0).addedLines());

        assertTrue(files.get(1).deleted());
        assertEquals("D.java", files.get(1).path());

        assertTrue(files.get(2).binary());
        assertTrue(files.get(2).hunks().isEmpty());
    }

    @Test
    void 줄수가_생략된_헤더와_CRLF_와_끝공백이_지워진_빈_문맥줄() {
        String diff = "diff --git a/A.java b/A.java\r\n--- a/A.java\r\n+++ b/A.java\r\n"
                + "@@ -1,3 +1,4 @@\r\n a\r\n\r\n+b\r\n c\r\n"
                + "@@ -9 +10 @@\r\n-x\r\n+y\r\n";
        List<Hunk> hunks = parser.parse(diff).get(0).hunks();
        assertEquals(2, hunks.size());
        assertEquals(List.of(new AddedLine(3, "b")), hunks.get(0).addedLines(), "빈 줄도 문맥 줄로 센다");
        assertEquals(List.of(new AddedLine(10, "y")), hunks.get(1).addedLines());
    }

    @Test
    void 추가된_줄이_빼기나_더하기로_시작해도_헷갈리지_않는다() {
        String diff = String.join("\n",
                "diff --git a/A.java b/A.java",
                "--- a/A.java",
                "+++ b/A.java",
                "@@ -1,2 +1,2 @@",
                "---counter;",
                "+++counter;",
                " x");
        Hunk h = parser.parse(diff).get(0).hunks().get(0);
        assertEquals(List.of(new AddedLine(1, "++counter;")), h.addedLines());
        assertEquals(1, h.removedCount());
    }

    @Test
    void 같은_입력이면_같은_Hunk_ID_내용이_다르면_다른_ID() {
        String id1 = parser.parse(MODIFIED).get(0).hunks().get(0).id();
        String id2 = parser.parse(MODIFIED).get(0).hunks().get(0).id();
        String id3 = parser.parse(MODIFIED.replace("+new5", "+other")).get(0).hunks().get(0).id();
        assertEquals(id1, id2);
        assertNotEquals(id1, id3);
        assertEquals(64, id1.length());
    }

    @Test
    void 한글_파일_이름을_원래_이름으로_읽는다() {
        // git은 영어가 아닌 이름을 "\355\232..."(UTF-8 바이트의 8진수)로 바꾸고 따옴표로 감싼다
        String quoted = "src/\\355\\232\\214\\354\\233\\220.java";
        List<FileDiff> files = parser.parse(String.join("\n",
                "diff --git \"a/" + quoted + "\" \"b/" + quoted + "\"",
                "new file mode 100644",
                "--- /dev/null",
                "+++ \"b/" + quoted + "\"",
                "@@ -0,0 +1 @@",
                "+class A {}",
                ""));
        assertEquals("src/회원.java", files.get(0).path());
        assertEquals("src/회원.java", files.get(0).hunks().get(0).filePath());
        assertEquals(1, new HunkFilter(HunkFilter.Limits.defaults()).filter(files).selected().size());
    }

    @Test
    void 머리말만_있는_한글_파일_이름도_읽는다() {
        List<FileDiff> files = parser.parse(
                "diff --git \"a/\\352\\260\\200.java\" \"b/\\352\\260\\200.java\"\nBinary files differ\n");
        assertEquals("가.java", files.get(0).path());
    }
}

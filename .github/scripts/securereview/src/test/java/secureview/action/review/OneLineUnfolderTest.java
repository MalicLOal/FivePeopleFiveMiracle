package secureview.action.review;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

class OneLineUnfolderTest {

    @Test
    void unfoldsOneLineMethodFromRealModelOutput() {
        // 12/6 시험 PR #11에서 진짜 모델이 보낸 모양 그대로
        String in = "    public FileInputStream openProfileImage(String fileName) throws IOException { java.nio.file.Path base = java.nio.file.Paths.get(\"/var/app/profiles\"); java.nio.file.Path resolved = base.resolve(fileName).normalize(); if (!resolved.startsWith(base)) { throw new SecurityException(\"Invalid file path\"); } return new FileInputStream(resolved.toFile()); }";
        String want = String.join("\n",
                "    public FileInputStream openProfileImage(String fileName) throws IOException {",
                "        java.nio.file.Path base = java.nio.file.Paths.get(\"/var/app/profiles\");",
                "        java.nio.file.Path resolved = base.resolve(fileName).normalize();",
                "        if (!resolved.startsWith(base)) {",
                "            throw new SecurityException(\"Invalid file path\");",
                "        }",
                "        return new FileInputStream(resolved.toFile());",
                "    }");
        assertEquals(want, OneLineUnfolder.unfold(in));
    }

    @Test
    void keepsSemicolonsAndBracesInsideStringsAndParentheses() {
        String in = "if (!java.util.regex.Pattern.matches(\"[a-z;{}]+\", name)) { throw new IllegalArgumentException(\"bad; {name}\"); } for (int i = 0; i < 3; i++) { run(i); }";
        String want = String.join("\n",
                "if (!java.util.regex.Pattern.matches(\"[a-z;{}]+\", name)) {",
                "    throw new IllegalArgumentException(\"bad; {name}\");",
                "}",
                "for (int i = 0; i < 3; i++) {",
                "    run(i);",
                "}");
        assertEquals(want, OneLineUnfolder.unfold(in));
    }

    @Test
    void keepsElseAndCatchOnTheClosingBraceLine() {
        String in = "try { if (isAllowedFileName) { openAllowedFile(); } else { rejectRequest(); } } catch (IOException e) { throw new UncheckedIOException(e); }";
        String want = String.join("\n",
                "try {",
                "    if (isAllowedFileName) {",
                "        openAllowedFile();",
                "    } else {",
                "        rejectRequest();",
                "    }",
                "} catch (IOException e) {",
                "    throw new UncheckedIOException(e);",
                "}");
        assertEquals(want, OneLineUnfolder.unfold(in));
    }

    @Test
    void leavesNormalCodeAlone() {
        String multi = "    PreparedStatement ps = c.prepareStatement(\"SELECT * FROM m WHERE email = ?\");\n    ps.setString(1, email);";
        assertSame(multi, OneLineUnfolder.unfold(multi));
        String comment = "int a = 1; int b = 2; // 이 줄은 주석이 있어서 나누지 않는다. 길게 써서 100자를 넘기기 위한 설명이에요...........";
        assertSame(comment, OneLineUnfolder.unfold(comment));
    }

    @Test
    void codeFixUnfoldsBeforeTrimming() {
        String[] src = {
            "class A {",
            "    public Process backup(String name) throws IOException {",
            "        return Runtime.getRuntime().exec(\"tar -czf /backup/\" + name + \".tar.gz /var/app/data\");",
            "    }",
            "}"};
        CodeFix fix = new CodeFix(2, 4,
                "    public Process backup(String name) throws IOException { if (!name.matches(\"[A-Za-z0-9._-]+\")) { throw new IllegalArgumentException(\"Invalid name\"); } return new ProcessBuilder(\"tar\", \"-czf\", \"/backup/\" + name + \".tar.gz\", \"/var/app/data\").start(); }");
        CodeFix trimmed = fix.trimmedAgainst(src);
        // 함수 첫 줄과 닫는 괄호는 같아서 잘려 나가고, 바뀌는 몸통만 남는다
        assertEquals(3, trimmed.startLine());
        assertEquals(3, trimmed.endLine());
        assertEquals(String.join("\n",
                "        if (!name.matches(\"[A-Za-z0-9._-]+\")) {",
                "            throw new IllegalArgumentException(\"Invalid name\");",
                "        }",
                "        return new ProcessBuilder(\"tar\", \"-czf\", \"/backup/\" + name + \".tar.gz\", \"/var/app/data\").start();"),
                trimmed.code());
    }
}

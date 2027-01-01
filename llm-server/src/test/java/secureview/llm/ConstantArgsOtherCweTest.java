package secureview.llm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 명령어 삽입(78), 경로 조작(22), XSS(79)에도 같은 상수 판정을 쓴다. 예시는 OWASP Benchmark 사례를 줄인 것. */
class ConstantArgsOtherCweTest {

    /** 3번 줄이 param, 4번 줄부터 body, 마지막 body 줄이 경고 줄. */
    private static boolean constant(int cwe, String... body) {
        StringBuilder src = new StringBuilder("public class A {\n  public void doPost(HttpServletRequest request, HttpServletResponse response) throws Exception {\n")
                .append("    String param = request.getParameter(\"x\");\n");
        for (String line : body) {
            src.append("    ").append(line).append('\n');
        }
        src.append("  }\n}\n");
        return ConstantArgs.isConstant(src.toString(), 3 + body.length, cwe);
    }

    @Test
    void commandWithConstantListIsConstant() {
        assertTrue(constant(78,
                "java.util.List<String> argList = new java.util.ArrayList<String>();",
                "argList.add(\"sh\");",
                "argList.add(\"-c\");",
                "argList.add(\"echo \" + \"safe\");",
                "ProcessBuilder pb = new ProcessBuilder(argList);"));
    }

    @Test
    void commandEnvironmentWithInputIsNotConstant() {
        assertFalse(constant(78,
                "String[] args = {\"sh\", \"-c\", \"echo\"};",
                "String[] argsEnv = {\"foo=\" + param};",
                "Process p = Runtime.getRuntime().exec(args, argsEnv);"));
    }

    @Test
    void nestedFileWithConstantNameIsConstant() {
        assertTrue(constant(22,
                "String bar = \"safe\";",
                "String fileName = org.owasp.benchmark.helpers.Utils.TESTFILES_DIR + bar;",
                "java.io.FileInputStream fis = new java.io.FileInputStream(new java.io.File(fileName));"));
    }

    @Test
    void fileWithInputIsNotConstant() {
        assertFalse(constant(22,
                "String fileName = org.owasp.benchmark.helpers.Utils.TESTFILES_DIR + param;",
                "java.io.FileInputStream fis = new java.io.FileInputStream(new java.io.File(fileName));"));
    }

    @Test
    void lowercaseFieldIsNotTrusted() {
        assertFalse(constant(22,
                "java.io.File f = new java.io.File(this.uploadDir, \"a.txt\");"));
    }

    @Test
    void systemPropertyIsTrusted() {
        assertTrue(constant(22,
                "java.io.File f = new java.io.File(System.getProperty(\"user.dir\"), \"a.txt\");"));
    }

    @Test
    void writerWithConstantIsConstantButInputIsNot() {
        assertTrue(constant(79, "response.getWriter().write(\"Parameter value: \" + \"safe\");"));
        assertFalse(constant(79, "response.getWriter().write(\"Parameter value: \" + param);"));
    }

    @Test
    void formatWithConstantArgumentsIsConstant() {
        assertTrue(constant(79,
                "Object[] obj = {\"a\", \"b\"};",
                "response.getWriter().format(java.util.Locale.US, \"%s %s\", obj);"));
    }

    @Test
    void unsupportedCweIsNotDecided() {
        assertFalse(constant(798, "String password = \"secret\";"));
    }

    @Test
    void nestedArrayChangeIsTracked() {
        assertFalse(constant(78,
                "String[][] commands = {{\"sh\", \"-c\", \"ls\"}};",
                "commands[0][2] = \"ls \" + param;",
                "Process p = Runtime.getRuntime().exec(commands[0]);"));
    }

    @Test
    void resolvedPathWithInputIsNotConstant() {
        assertFalse(constant(22, "byte[] b = Files.readAllBytes(Paths.get(\"/data\").resolve(param));"));
        assertFalse(constant(22, "Object r = new FileSystemResource(Paths.get(\"/data\").resolve(param));"));
        assertFalse(constant(22, "Path base = Path.of(param);", "Path p = base.resolve(\"a.txt\");"));
        assertTrue(constant(22, "Object r = new FileSystemResource(Paths.get(\"/data\").resolve(\"a.txt\"));"));
    }

    /** 같은 줄에 안전한 경로가 있어도 입력이 들어가는 쪽을 놓치면 안 된다. */
    @Test
    void constantPathNextToInputDoesNotHideTraversal() {
        assertFalse(constant(22, "Files.copy(Path.of(\"/data/a\"), current.resolveSibling(param));"));
        assertFalse(constant(22, "Files.copy(Path.of(\"/data/a\"), FileSystems.getDefault().getPath(param));"));
        assertFalse(constant(22, "ZipFile z = new ZipFile(param); File f = new File(\"/data/a\");"));
        assertFalse(constant(22, "JarFile z = new JarFile(param); File f = new File(\"/data/a\");"));
        assertFalse(constant(22, "PrintWriter w = new PrintWriter(param + \".txt\"); File f = new File(\"/data/a\");"));
        assertTrue(constant(22, "Path p = FileSystems.getDefault().getPath(\"/data\", \"a.txt\");"));
    }

    /** String.format은 문자열을 만들 뿐 출력이 아니다. 같은 줄의 다른 값을 대신 판정하면 안 된다. */
    @Test
    void constantFormatNextToInputDoesNotHideXss() {
        assertFalse(constant(79, "return \"<h1>\" + param + String.format(\"%d\", 1);"));
    }
}

import javax.tools.*;
import java.nio.file.*;
import java.util.*;

public class JavaCompileService {

    public CompileResult compile(String fileName, byte[] source) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("JDK가 아닌 JRE에서 실행 중입니다.");
        }

        // 파일명 검증: 경로 문자 포함 금지, 반드시 .java로 끝나는 단순 파일명만 허용 (경로 조작 방지)
        if (fileName == null || !fileName.matches("[A-Za-z_$][A-Za-z0-9_$]*\\.java")) {
            throw new IllegalArgumentException("허용되지 않는 파일명입니다: " + fileName);
        }

        // 요청마다 독립된 임시 폴더 사용
        Path workDir = Files.createTempDirectory("compile-");
        Path srcDir = Files.createDirectories(workDir.resolve("src"));
        Path outDir = Files.createDirectories(workDir.resolve("out"));

        Path srcFile = srcDir.resolve(fileName).normalize();
        if (!srcFile.getParent().equals(srcDir)) {
            throw new IllegalArgumentException("허용되지 않는 파일 경로입니다.");
        }
        Files.write(srcFile, source);

        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fm =
                 compiler.getStandardFileManager(diagnostics, null, java.nio.charset.StandardCharsets.UTF_8)) {

            Iterable<? extends JavaFileObject> units = fm.getJavaFileObjects(srcFile);
            List<String> options = List.of(
                "-d", outDir.toString(),
                "--release", "17",
                "-encoding", "UTF-8",
                "-proc:none"          // 어노테이션 프로세서 실행 차단 (보안)
            );

            boolean success = compiler.getTask(null, fm, diagnostics, options, null, units).call();
            return new CompileResult(success, outDir, diagnostics.getDiagnostics());
        }
    }
}

import javax.tools.*;
import java.nio.file.*;
import java.util.*;

public class JavaCompileService {

    public CompileResult compile(String fileName, byte[] source) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("JDK가 아닌 JRE에서 실행 중입니다.");
        }

        // 요청마다 독립된 임시 폴더 사용
        Path workDir = Files.createTempDirectory("compile-");
        Path srcDir = Files.createDirectories(workDir.resolve("src"));
        Path outDir = Files.createDirectories(workDir.resolve("out"));

        Path srcFile = srcDir.resolve(fileName);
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

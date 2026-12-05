package secureview.action.validation;

import java.nio.file.*;
import java.util.*;
import javax.tools.*;

/** Standalone Java 17 compilation; never runs submitted classes or processors. */
public final class JavaCompileValidator {
    public static boolean compile(String path, String source) throws Exception {
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) return false;
        String name = path.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        if (!name.matches("[A-Za-z_$][A-Za-z0-9_$]*\\.java")) return false;
        Path temp = Files.createTempDirectory("sr-compile-");
        try {
            Path input = temp.resolve(name);
            Path output = Files.createDirectory(temp.resolve("classes"));
            Path empty = Files.createDirectory(temp.resolve("empty"));
            Files.writeString(input, source);
            var diagnostics = new DiagnosticCollector<JavaFileObject>();
            try (var fm = compiler.getStandardFileManager(diagnostics, Locale.ROOT, java.nio.charset.StandardCharsets.UTF_8)) {
                return Boolean.TRUE.equals(compiler.getTask(null, fm, diagnostics,
                    List.of("--release", "17", "-proc:none", "-implicit:none", "-classpath", empty.toString(), "-sourcepath", empty.toString(), "-d", output.toString()),
                    null, fm.getJavaFileObjects(input)).call());
            }
        } finally {
            try (var files = Files.walk(temp)) {
                for (Path p : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }
}

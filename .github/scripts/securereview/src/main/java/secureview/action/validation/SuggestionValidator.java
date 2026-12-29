package secureview.action.validation;

import java.util.*;
import java.net.URI;
import javax.tools.*;
import com.sun.source.util.JavacTask;
import secureview.action.review.CodeFix;

/** Fail closed: syntax plus independent analyzer evidence, never executes submitted code. */
public final class SuggestionValidator {
    public record Warning(String rule, String fingerprint) {}
    public interface Analyzer {
        Set<Warning> scan(String path, String source) throws Exception;
    }
    public record Result(boolean passed, String reason) {}
    public static Result validate(String path, String source, List<CodeFix> fixes,
                                  Set<Warning> targets, Analyzer analyzer) {
        if (analyzer == null || targets.isEmpty()) return new Result(false, "독립 분석기/경고 식별자 미연결");
        try {
            String patched = apply(source, fixes);
            // 원래 파일부터 읽지 못하면(Java 21 문법 등) 수정안의 문법은 판단할 수 없다
            if (patched.equals(source) || !syntaxOk(patched) && syntaxOk(source)) return new Result(false, "변경 없음 또는 Java 구문 오류");
            Set<Warning> before = Set.copyOf(analyzer.scan(path, source));
            Set<Warning> after = Set.copyOf(analyzer.scan(path, patched));
            if (!before.containsAll(targets)) return new Result(false, "기존 경고 재현 실패");
            if (targets.stream().anyMatch(after::contains)) return new Result(false, "대상 경고 잔존");
            if (!before.containsAll(after)) return new Result(false, "새 경고 발생");
            return new Result(true, "사전 검증 통과");
        } catch (Exception e) { return new Result(false, "검증 실패: " + e.getClass().getSimpleName()); }
    }
    public static String apply(String source, List<CodeFix> fixes) {
        var lines = new ArrayList<>(Arrays.asList(source.split("\\r?\\n", -1)));
        var ordered = new ArrayList<>(fixes);
        ordered.sort(Comparator.comparingInt(CodeFix::startLine).reversed());
        int originalSize = lines.size();
        int limit = originalSize+1;
        for (CodeFix f : ordered) {
            if (!f.fitsIn(originalSize) || f.endLine() >= limit) throw new IllegalArgumentException("invalid/overlapping fix");
            lines.subList(f.startLine()-1, f.endLine()).clear();
            lines.addAll(f.startLine()-1, Arrays.asList(f.code().split("\\r?\\n", -1)));
            limit = f.startLine();
        }
        return String.join("\n", lines);
    }
    public static boolean syntaxOk(String source) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) return false;
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        var file = new SimpleJavaFileObject(URI.create("string:///Review.java"), JavaFileObject.Kind.SOURCE) {
            public CharSequence getCharContent(boolean ignore) { return source; }
        };
        try (var manager = compiler.getStandardFileManager(diagnostics, null, null)) {
            var task = (JavacTask) compiler.getTask(null, manager, diagnostics, List.of("-proc:none", "--release", "17"), null, List.of(file));
            task.parse();
            return diagnostics.getDiagnostics().stream().noneMatch(d -> d.getKind() == Diagnostic.Kind.ERROR);
        }
    }
}

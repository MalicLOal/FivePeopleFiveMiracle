package secureview.action.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import secureview.action.validation.SuggestionValidator.Warning;

/**
 * 수정안 검증에 쓰는 "독립 분석기". GitHub 러너에 이미 깔린 Semgrep을 같은 규칙으로 한 파일에만 다시 돌린다.
 *
 * <p>경고 식별자(fingerprint)에는 줄 번호를 넣지 않는다. 고친 코드가 줄 수를 바꾸면 아래쪽 경고의 줄 번호가 모두 밀려서,
 * 줄 번호를 넣으면 "새 경고가 생겼다"로 잘못 판단하기 때문이다. 대신 규칙 이름과 경고 난 코드(공백 제거)를 쓴다.
 * Semgrep JSON의 {@code extra.lines}는 로그인하지 않으면 비어 있을 수 있어서, 코드는 원본에서 직접 잘라 온다.
 *
 * <p>제출된 코드는 실행하지 않는다. 임시 폴더에 파일로 쓰고 Semgrep이 읽기만 한다.
 */
public final class SemgrepAnalyzer implements SuggestionValidator.Analyzer {

    /** 경고 하나: 식별자와 시작 줄 (줄은 어떤 경고가 이번 결과의 대상인지 고를 때만 쓴다) */
    public record Hit(Warning warning, int line) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String semgrep;
    private final String rules;
    private final Duration timeout;

    public SemgrepAnalyzer(String semgrep, String rules, Duration timeout) {
        this.semgrep = semgrep;
        this.rules = rules;
        this.timeout = timeout;
    }

    /**
     * 러너에서 쓸 수 있으면 만든다. 규칙 파일이 없거나 semgrep 명령이 없으면 null (그러면 수정안 검증을 건너뛴다).
     */
    public static SemgrepAnalyzer fromEnvironment(String rules) {
        if (rules == null || rules.isBlank() || !Files.isRegularFile(Path.of(rules))) {
            return null;
        }
        SemgrepAnalyzer a = new SemgrepAnalyzer("semgrep", rules, Duration.ofSeconds(60));
        try {
            Process p = new ProcessBuilder(a.semgrep, "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0 ? a : null;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    @Override
    public Set<Warning> scan(String path, String source) throws Exception {
        Set<Warning> out = new LinkedHashSet<>();
        for (Hit h : hits(path, source)) {
            out.add(h.warning());
        }
        return out;
    }

    /** 파일 하나를 검사해 경고 목록을 돌려준다. Semgrep이 실패하면 예외 (검증은 실패로 처리된다) */
    public List<Hit> hits(String path, String source) throws Exception {
        String name = Path.of(path.replace('\\', '/')).getFileName().toString();
        if (!name.matches("[\\p{L}\\p{N}_$.-]{1,200}\\.java")) {
            throw new IOException("Java 파일 이름이 아님: " + name);
        }
        Path dir = Files.createTempDirectory("sr-semgrep-");
        try {
            Path file = dir.resolve(name);
            Files.writeString(file, source, StandardCharsets.UTF_8);
            Path out = dir.resolve("out.json");
            Process p = new ProcessBuilder(semgrep, "scan", "--config", rules, "--metrics=off", "--quiet",
                    "--disable-version-check", "--json", "--output", out.toString(), file.toString())
                    .redirectErrorStream(true)
                    .start();
            p.getInputStream().readAllBytes();
            if (!p.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                throw new IOException("Semgrep 시간 초과");
            }
            if (p.exitValue() != 0 || !Files.isRegularFile(out)) {
                throw new IOException("Semgrep 실패 (종료 코드 " + p.exitValue() + ")");
            }
            return parse(Files.readString(out), source);
        } finally {
            try (var files = Files.walk(dir)) {
                for (Path f : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(f);
                }
            }
        }
    }

    /** Semgrep JSON 결과를 경고 목록으로. 테스트에서 Semgrep 없이 부르려고 따로 뺐다 */
    static List<Hit> parse(String json, String source) throws IOException {
        JsonNode root = JSON.readTree(json);
        if (root.path("errors").isArray() && !root.path("errors").isEmpty()) {
            throw new IOException("Semgrep 오류 " + root.path("errors").size() + "건");
        }
        String[] lines = source.split("\r?\n", -1);
        List<Hit> out = new ArrayList<>();
        for (JsonNode r : root.path("results")) {
            String rule = shortRule(r.path("check_id").asText(""));
            int start = r.path("start").path("line").asInt(0);
            int end = Math.max(start, r.path("end").path("line").asInt(start));
            if (rule.isEmpty() || start < 1 || start > lines.length) {
                continue;
            }
            StringBuilder code = new StringBuilder();
            for (int l = start; l <= Math.min(end, lines.length); l++) {
                code.append(lines[l - 1]);
            }
            out.add(new Hit(new Warning(rule, fingerprint(rule, code.toString())), start));
        }
        return out;
    }

    /** 규칙 파일 경로가 붙은 check_id(예: home.runner.work...secureview-java-sqli)에서 마지막 이름만 남긴다 */
    static String shortRule(String checkId) {
        int dot = checkId.lastIndexOf('.');
        return dot < 0 ? checkId : checkId.substring(dot + 1);
    }

    /** 규칙 + 공백을 뺀 코드의 해시. 같은 코드에 같은 규칙이면 줄이 밀려도 같은 경고로 본다 */
    public static String fingerprint(String rule, String code) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest((rule + "\n" + code.replaceAll("\\s+", "")).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h, 0, 12);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

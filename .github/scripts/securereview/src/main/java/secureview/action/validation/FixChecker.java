package secureview.action.validation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import secureview.action.review.CodeFix;
import secureview.action.review.ReviewFinding;
import secureview.action.validation.SuggestionValidator.Warning;

/**
 * AI가 만든 수정안을 댓글에 올리기 전에 검사한다 (채무진 님의 {@link SuggestionValidator}를 Action에 연결).
 * <ol>
 *   <li>고친 코드를 파일에 끼워 넣고 Java 문법 검사</li>
 *   <li>고치기 전·후 파일을 Semgrep으로 다시 검사: 이 결과의 경고가 사라지고, 새 경고가 생기지 않아야 통과</li>
 * </ol>
 * 통과하면 댓글에 ✅를 붙이고, 통과 못 하면 코드는 숨기고 설명만 남긴다. 분석기를 못 쓰면 검사하지 않는다.
 */
public final class FixChecker {

    public enum Status { PASSED, FAILED, NOT_CHECKED }

    public record Check(Status status, String reason) {
        public static final Check NOT_CHECKED = new Check(Status.NOT_CHECKED, null);
    }

    /** 한 PR에서 검사할 수정안 수 상한. Semgrep 한 번에 몇 초가 걸려서, 큰 PR에서 시간을 다 쓰지 않게 */
    static final int MAX_CHECKS = 12;

    /** 파일 하나를 검사해 경고와 줄을 돌려준다. 러너에서는 {@link SemgrepAnalyzer#hits}, 테스트에서는 가짜 */
    @FunctionalInterface
    public interface Scanner {
        List<SemgrepAnalyzer.Hit> hits(String path, String source) throws Exception;
    }

    private final Scanner analyzer;
    private final Map<String, List<SemgrepAnalyzer.Hit>> cache = new HashMap<>();
    private int used;

    /** @param analyzer null이면 아무것도 검사하지 않는다 */
    public FixChecker(Scanner analyzer) {
        this.analyzer = analyzer;
    }

    public boolean enabled() {
        return analyzer != null;
    }

    /**
     * @param path   저장소 기준 파일 경로
     * @param source head 파일 전체
     * @param f      수정안이 있는 결과
     */
    public Check check(String path, String source, ReviewFinding f) {
        if (analyzer == null || f.fix() == null || source == null) {
            return Check.NOT_CHECKED;
        }
        if (used >= MAX_CHECKS) {
            return new Check(Status.NOT_CHECKED, "검사 개수 상한(" + MAX_CHECKS + "개)을 넘음");
        }
        used++;
        String[] src = source.split("\r?\n", -1);
        CodeFix fix = f.fix().trimmedAgainst(src);
        if (fix == null || !fix.fitsIn(src.length)) {
            return new Check(Status.FAILED, "고친 코드의 줄 범위가 파일과 맞지 않음");
        }
        try {
            List<SemgrepAnalyzer.Hit> before = before(path, source);
            int lo = Math.min(f.line(), fix.startLine());
            int hi = Math.max(Math.max(f.line(), f.endLine()), fix.endLine());
            Set<Warning> targets = before.stream()
                    .filter(h -> h.line() >= lo && h.line() <= hi)
                    .map(SemgrepAnalyzer.Hit::warning)
                    .collect(Collectors.toSet());
            if (targets.isEmpty()) {
                return new Check(Status.NOT_CHECKED, "Semgrep이 이 줄에서 경고를 다시 찾지 못해 비교할 수 없음");
            }
            SuggestionValidator.Result r = SuggestionValidator.validate(path, source, List.of(fix), targets,
                    (p, s) -> s.equals(source)
                            ? before.stream().map(SemgrepAnalyzer.Hit::warning).collect(Collectors.toSet())
                            : analyzer.hits(p, s).stream().map(SemgrepAnalyzer.Hit::warning).collect(Collectors.toSet()));
            if (r.passed() && !SuggestionValidator.syntaxOk(source)) {
                return new Check(Status.NOT_CHECKED, "원래 파일을 Java 17 문법으로 읽지 못해 수정안의 문법을 확인하지 못함");
            }
            return new Check(r.passed() ? Status.PASSED : Status.FAILED, r.reason());
        } catch (Exception e) {
            return new Check(Status.NOT_CHECKED, "검사 중 오류: " + e.getMessage());
        }
    }

    private List<SemgrepAnalyzer.Hit> before(String path, String source) throws Exception {
        String key = path + "\n" + source.hashCode() + "\n" + source.length();
        List<SemgrepAnalyzer.Hit> hit = cache.get(key);
        if (hit == null) {
            hit = analyzer.hits(path, source);
            cache.put(key, hit);
        }
        return hit;
    }
}

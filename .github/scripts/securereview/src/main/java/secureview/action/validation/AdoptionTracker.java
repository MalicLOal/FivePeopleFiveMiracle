package secureview.action.validation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import secureview.action.validation.SuggestionValidator.Warning;

/**
 * 반영률: 지난 리뷰에서 "고치세요"라고 한 곳을 다음 커밋에서 실제로 고쳤는지 센다
 * (채무진 님의 {@link WarningSnapshot}, {@link AdoptionMetrics}를 Action에 연결).
 *
 * <p>저장 위치는 PR 요약 댓글이다. 이번에 알려 준 고칠 곳을 {@link WarningSnapshot}으로 만들어 숨은 표시로 붙여 두고,
 * 다음 실행 때 그 댓글을 덮어쓰기 전에 읽어서 이번 커밋의 Semgrep 결과와 비교한다. 서버나 파일 저장소가 필요 없다.
 *
 * <p>"고쳤다"는 LLM 판단이 아니라 Semgrep 결과로 센다. 같은 파일·같은 종류(CWE)·같은 코드(공백 제외)의 경고가
 * 이번 커밋에 없으면 고친 것이다. 줄 번호는 보지 않는다(위쪽 코드가 바뀌면 줄이 밀리기 때문).
 */
public final class AdoptionTracker {

    public static final String MARKER_PREFIX = "<!-- securereview-proposed:";
    private static final Pattern MARKER = Pattern.compile(Pattern.quote(MARKER_PREFIX) + "([A-Za-z0-9+/=]{1,200000}) -->");

    /**
     * @param previousCommit 비교 기준이 된 지난 리뷰의 커밋
     * @param resolved       고친 곳
     * @param remaining      아직 남은 곳
     * @param unknown        파일이 이번 PR에서 빠지는 등 확인하지 못한 곳
     */
    public record Outcome(String previousCommit, int resolved, int remaining, int unknown) {
        public int proposed() {
            return resolved + remaining + unknown;
        }

        /** 확인한 곳 중 고친 비율(%). 확인한 곳이 없으면 null */
        public Double rate() {
            return new AdoptionMetrics.Result(resolved, remaining, unknown).resolutionRate();
        }
    }

    private static final String OUTCOME_PREFIX = "<!-- securereview-adoption:";
    private static final Pattern OUTCOME = Pattern.compile(Pattern.quote(OUTCOME_PREFIX)
            + "([0-9a-f]{7,40}):([0-9]{1,6}):([0-9]{1,6}):([0-9]{1,6}) -->");

    private AdoptionTracker() {
    }

    /** 반영률 결과를 요약 댓글에 남겨 두는 표시. 같은 커밋을 다시 돌렸을 때 결과를 다시 보여 주려고 쓴다 */
    public static String outcomeMarker(Outcome o) {
        return OUTCOME_PREFIX + o.previousCommit() + ":" + o.resolved() + ":" + o.remaining() + ":" + o.unknown() + " -->";
    }

    public static Optional<Outcome> readOutcome(String commentBody) {
        if (commentBody == null) {
            return Optional.empty();
        }
        Matcher m = OUTCOME.matcher(commentBody);
        if (!m.find()) {
            return Optional.empty();
        }
        return Optional.of(new Outcome(m.group(1), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)),
                Integer.parseInt(m.group(4))));
    }

    /** 경고 하나의 식별자. rule에 파일 경로를 넣어, 파일이 이번 PR에서 검사됐는지 나중에 가려낼 수 있게 한다 */
    public static Warning warning(String path, String cwe, String code) {
        return new Warning(cwe + "@" + path, SemgrepAnalyzer.fingerprint(cwe, code));
    }

    static String pathOf(Warning w) {
        int at = w.rule().indexOf('@');
        return at < 0 ? "" : w.rule().substring(at + 1);
    }

    /** 요약 댓글에 붙일 숨은 표시 */
    public static String marker(String scope, String commit, Set<Warning> proposed) {
        try {
            Path tmp = Files.createTempDirectory("sr-snap-");
            Path file = tmp.resolve("snapshot");
            try {
                new WarningSnapshot(scope, commit, proposed).save(file);
                return MARKER_PREFIX + Base64.getEncoder().encodeToString(Files.readAllBytes(file)) + " -->";
            } finally {
                Files.deleteIfExists(file);
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            return "";
        }
    }

    /** 지난 요약 댓글에서 숨은 표시를 읽는다. 없거나 깨졌으면 빈 값 */
    public static Optional<WarningSnapshot> read(String commentBody) {
        if (commentBody == null) {
            return Optional.empty();
        }
        Matcher m = MARKER.matcher(commentBody);
        if (!m.find()) {
            return Optional.empty();
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(m.group(1));
            Path tmp = Files.createTempDirectory("sr-snap-");
            Path file = tmp.resolve("snapshot");
            try {
                Files.write(file, bytes);
                return Optional.of(WarningSnapshot.load(file));
            } finally {
                Files.deleteIfExists(file);
                Files.deleteIfExists(tmp);
            }
        } catch (IOException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * @param previous     지난 리뷰의 스냅샷
     * @param scope        이번 PR (다른 PR의 스냅샷이면 비교하지 않는다)
     * @param commit       이번 커밋 (같은 커밋을 다시 돌린 거면 비교하지 않는다)
     * @param current      이번 커밋의 Semgrep 경고 전체
     * @param scannedPaths 이번에 Semgrep이 검사한 파일들. 여기 없는 파일의 경고는 확인 못 한 것으로 센다
     * @return 비교할 수 없으면 빈 값
     */
    public static Optional<Outcome> compare(WarningSnapshot previous, String scope, String commit,
                                            Set<Warning> current, Set<String> scannedPaths) {
        if (previous == null || !previous.scope().equals(scope) || previous.commit().equals(commit)
                || previous.warnings().isEmpty()) {
            return Optional.empty();
        }
        Set<Warning> checkable = new HashSet<>();
        int unknown = 0;
        for (Warning w : previous.warnings()) {
            if (scannedPaths.contains(pathOf(w))) {
                checkable.add(w);
            } else {
                unknown++;
            }
        }
        AdoptionMetrics.Result r = AdoptionMetrics.compare(checkable, current, true);
        return Optional.of(new Outcome(previous.commit(), r.resolved(), r.remaining(), unknown));
    }
}

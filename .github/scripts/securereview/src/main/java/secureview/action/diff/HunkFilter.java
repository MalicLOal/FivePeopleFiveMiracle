package secureview.action.diff;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 검토할 Hunk만 골라낸다. 고르지 않은 것은 이유와 함께 남겨서 요약 댓글에 보여준다.
 * 규칙: docs/HUNK_CODE_REVIEW_DESIGN.md 5절
 */
public final class HunkFilter {

    /** 한 번 실행에 검토하는 한도. 기본값은 설계 문서 10절. */
    public record Limits(int maxFiles, int maxHunks, int maxHunkBytes) {
        public static Limits defaults() {
            return new Limits(20, 20, 20_000);
        }
    }

    /** 검토하지 않은 파일이나 Hunk. header가 null이면 파일 전체를 건너뛴 것. */
    public record Skipped(String filePath, String header, String reason) {
    }

    public record Result(List<Hunk> selected, List<Skipped> skipped) {
    }

    private static final Pattern GENERATED =
            Pattern.compile("(^|/)(build|target|generated|generated-sources)/");

    /** SecuReview 자기 코드와 일부러 취약하게 만든 데모 예제. 검토하면 한도만 잡아먹는다 */
    private static final String SELF_DIR = ".github/scripts/securereview/";

    private final Limits limits;

    public HunkFilter(Limits limits) {
        this.limits = limits;
    }

    public Result filter(List<FileDiff> files) {
        List<Hunk> selected = new ArrayList<>();
        List<Skipped> skipped = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        int fileCount = 0;

        for (FileDiff f : files) {
            String fileReason = fileSkipReason(f);
            if (fileReason != null) {
                skipped.add(new Skipped(f.path(), null, fileReason));
                continue;
            }

            List<Hunk> candidates = new ArrayList<>();
            for (Hunk h : f.hunks()) {
                String reason = hunkSkipReason(h, seenIds);
                if (reason != null) {
                    skipped.add(new Skipped(h.filePath(), h.header(), reason));
                } else {
                    seenIds.add(h.id());
                    candidates.add(h);
                }
            }
            if (candidates.isEmpty()) {
                continue;
            }

            if (fileCount >= limits.maxFiles()) {
                skipped.add(new Skipped(f.path(), null, "파일 수 한도(" + limits.maxFiles() + "개) 초과"));
                continue;
            }
            fileCount++;

            for (Hunk h : candidates) {
                if (selected.size() >= limits.maxHunks()) {
                    skipped.add(new Skipped(h.filePath(), h.header(),
                            "Hunk 수 한도(" + limits.maxHunks() + "개) 초과"));
                } else {
                    selected.add(h);
                }
            }
        }
        return new Result(selected, skipped);
    }

    private static String fileSkipReason(FileDiff f) {
        if (f.deleted()) {
            return "삭제된 파일";
        }
        if (f.binary()) {
            return "이진 파일";
        }
        if (!f.path().endsWith(".java")) {
            return "Java 파일이 아님 (지금은 Java만 검토)";
        }
        if (f.path().startsWith(SELF_DIR)) {
            return "SecuReview 자기 코드·데모 예제";
        }
        if (GENERATED.matcher(f.path()).find()) {
            return "빌드·생성된 파일";
        }
        return null;
    }

    private String hunkSkipReason(Hunk h, Set<String> seenIds) {
        if (h.deletionOnly()) {
            return "삭제만 있는 변경";
        }
        if (commentOrBlankOnly(h)) {
            return "주석·빈 줄만 바뀜";
        }
        int bytes = h.patch().getBytes(StandardCharsets.UTF_8).length;
        if (bytes > limits.maxHunkBytes()) {
            return "Hunk가 너무 큼 (" + bytes + "바이트, 한도 " + limits.maxHunkBytes() + ")";
        }
        if (seenIds.contains(h.id())) {
            return "중복 Hunk";
        }
        return null;
    }

    private static boolean commentOrBlankOnly(Hunk h) {
        for (AddedLine a : h.addedLines()) {
            String t = a.code().trim();
            boolean comment = t.isEmpty() || t.startsWith("//") || t.startsWith("/*")
                    || t.startsWith("*") || t.startsWith("*/");
            if (!comment) {
                return false;
            }
        }
        return true;
    }
}

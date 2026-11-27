package secureview.action;

import java.time.Duration;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import secureview.action.diff.HunkFilter;
import secureview.action.review.ResultValidator.Placed;
import secureview.action.review.ReviewFinding;

/** 댓글 본문 만들기. 소스 전체나 모델 응답 원문은 넣지 않는다 (설계 문서 7절). */
public final class CommentFormatter {

    /** 진행 상황·요약 댓글을 찾는 표시. PR마다 이 댓글 하나를 계속 고쳐 쓴다. */
    public static final String STATUS_MARKER = "<!-- securereview-status -->";

    private static final Pattern FINDING_MARKER = Pattern.compile("<!-- securereview-id: (\\S+) -->");

    private CommentFormatter() {
    }

    // ---------- 인라인 댓글 ----------

    /** 같은 head SHA에서 같은 결과면 같은 값. 재실행 때 중복 게시를 막는다. */
    public static String findingKey(String findingId, String headSha) {
        return findingId + "@" + headSha;
    }

    public static Set<String> extractFindingKeys(Collection<String> bodies) {
        Set<String> keys = new HashSet<>();
        for (String body : bodies) {
            Matcher m = FINDING_MARKER.matcher(body);
            while (m.find()) {
                keys.add(m.group(1));
            }
        }
        return keys;
    }

    public static String inlineBody(Placed p, String headSha) {
        ReviewFinding f = p.finding();
        StringBuilder sb = new StringBuilder();
        sb.append("### 🔒 SecuReview: ").append(f.title()).append('\n');
        sb.append('`').append(f.cwe()).append("` · 심각도 **").append(f.severity()).append("** · 확신도 ")
                .append(percent(f.confidence())).append("\n\n");
        sb.append(f.explanation()).append("\n\n");
        if (!f.evidenceLines().isEmpty()) {
            sb.append("**근거 줄**: ").append(joinLines(f.evidenceLines())).append('\n');
        }
        if (f.suggestion() != null && !f.suggestion().isBlank()) {
            sb.append("**수정 방향**: ").append(f.suggestion()).append('\n');
        }
        sb.append("\n<sub>자동 검토 결과입니다. 틀린 판정이면 이 댓글에 답글로 알려 주세요.</sub>\n");
        sb.append("<!-- securereview-id: ").append(findingKey(f.id(), headSha)).append(" -->");
        return sb.toString();
    }

    // ---------- 진행 상황 댓글 ----------

    public enum Phase { COLLECTING, REVIEWING, POSTING }

    public static String running(Phase phase, int done, int total, String currentFile, Duration elapsed,
                                 String headSha) {
        StringBuilder sb = new StringBuilder();
        sb.append("## ⏳ SecuReview 검토 중\n\n");
        sb.append("| 단계 | 상태 |\n|---|---|\n");
        sb.append("| 1. 바뀐 코드 수집 | ").append(phase == Phase.COLLECTING ? "🔄 진행 중" : "✅ 완료").append(" |\n");

        String review;
        if (phase == Phase.COLLECTING) {
            review = "⏸️ 대기";
        } else if (phase == Phase.REVIEWING) {
            review = "🔄 " + done + "/" + total + " 완료"
                    + (currentFile == null ? "" : " · 지금 `" + escape(currentFile) + "`");
        } else {
            review = "✅ " + total + "/" + total + " 완료";
        }
        sb.append("| 2. 변경 덩어리(Hunk) 검토 | ").append(review).append(" |\n");
        sb.append("| 3. 댓글 게시 | ").append(phase == Phase.POSTING ? "🔄 진행 중" : "⏸️ 대기").append(" |\n\n");
        sb.append("경과 ").append(formatDuration(elapsed)).append(" · 커밋 `").append(shortSha(headSha)).append("`\n\n");
        sb.append("<sub>이 댓글은 진행에 따라 자동으로 바뀌고, 끝나면 결과 요약으로 바뀝니다.</sub>\n");
        sb.append(STATUS_MARKER);
        return sb.toString();
    }

    public static String crashed(String message, Duration elapsed, String headSha) {
        return "## ❌ SecuReview 검토를 마치지 못했습니다\n\n"
                + "이유: " + message + "\n\n"
                + "경과 " + formatDuration(elapsed) + " · 커밋 `" + shortSha(headSha) + "`\n\n"
                + "<sub>Actions 탭의 실행 로그에서 자세한 내용을 볼 수 있습니다.</sub>\n"
                + STATUS_MARKER;
    }

    // ---------- 결과 요약 댓글 ----------

    public static String summary(ReviewReport r, String headSha) {
        StringBuilder sb = new StringBuilder();
        boolean problems = !r.failed.isEmpty() || r.postingError != null;
        sb.append(problems ? "## ⚠️ SecuReview 검토 완료 (일부 문제 있음)\n\n" : "## ✅ SecuReview 검토 완료\n\n");

        int totalTp = r.inline.size() + r.unplaced.size();
        if (r.totalHunks == 0) {
            sb.append("검토할 Java 변경이 없습니다.\n\n");
        } else if (totalTp == 0 && r.failed.isEmpty()) {
            sb.append("검토한 변경에서 취약점을 찾지 못했습니다.\n\n");
        } else if (totalTp > 0) {
            sb.append("**취약점 의심 ").append(totalTp).append("건**을 찾았습니다.");
            if (!r.inline.isEmpty()) {
                sb.append(" 해당 줄에 댓글을 달았습니다 (Files changed 탭).");
            }
            sb.append("\n\n");
        } else {
            sb.append("취약점은 찾지 못했지만, 검토하지 못한 변경이 있습니다.\n\n");
        }

        sb.append("| 항목 | 수 |\n|---|---|\n");
        sb.append("| 검토한 Hunk | ").append(r.reviewedHunks).append(" / ").append(r.totalHunks).append(" |\n");
        sb.append("| 🔴 취약점 (줄에 댓글) | ").append(r.inline.size()).append(" |\n");
        if (!r.unplaced.isEmpty()) {
            sb.append("| 🟠 취약점 (위치 확인 필요) | ").append(r.unplaced.size()).append(" |\n");
        }
        sb.append("| ⚪ 판정 불가 | ").append(r.undecided.size()).append(" |\n");
        sb.append("| 🟢 오탐 추정 | ").append(r.falsePositive.size()).append(" |\n");
        if (!r.failed.isEmpty()) {
            sb.append("| ❗ 검토 실패 | ").append(r.failed.size()).append(" |\n");
        }
        sb.append("| 건너뜀 | ").append(r.skipped.size()).append(" |\n\n");

        if (r.postingError != null) {
            sb.append("> ❗ **인라인 댓글을 달지 못했습니다**: ").append(r.postingError).append("\n\n");
        }

        if (!r.unplaced.isEmpty()) {
            sb.append("### 🟠 위치 확인이 필요한 취약점\n");
            sb.append("근거가 이번 변경 밖에 있거나 GitHub가 그 줄에 댓글을 받지 않아 줄 댓글 대신 여기에 적습니다.\n\n");
            findingTable(sb, r.unplaced);
        }
        if (!r.failed.isEmpty()) {
            sb.append("### ❗ 검토하지 못한 변경\n");
            sb.append("아래 변경은 **안전하다는 뜻이 아닙니다**. 검토 자체가 실패했습니다.\n\n");
            sb.append("| 위치 | 이유 |\n|---|---|\n");
            for (ReviewReport.FailedHunk f : r.failed) {
                sb.append("| `").append(escape(f.hunk().location())).append("` | ").append(escape(f.reason())).append(" |\n");
            }
            sb.append('\n');
        }
        if (!r.undecided.isEmpty()) {
            details(sb, "⚪ 판정 불가 " + r.undecided.size() + "건 (사람이 확인 필요)", r.undecided);
        }
        if (!r.falsePositive.isEmpty()) {
            details(sb, "🟢 오탐 추정 " + r.falsePositive.size() + "건", r.falsePositive);
        }
        if (!r.skipped.isEmpty()) {
            sb.append("<details><summary>건너뛴 변경 ").append(r.skipped.size()).append("건</summary>\n\n");
            sb.append("| 위치 | 이유 |\n|---|---|\n");
            for (HunkFilter.Skipped s : r.skipped) {
                String where = s.header() == null ? s.filePath() + " (파일 전체)" : s.filePath() + " " + shortHeader(s.header());
                sb.append("| `").append(escape(where)).append("` | ").append(escape(s.reason())).append(" |\n");
            }
            sb.append("\n</details>\n\n");
        }

        sb.append("<sub>검토기 `").append(escape(r.reviewerName)).append("` · 소요 ").append(formatDuration(r.elapsed))
                .append(" · 커밋 `").append(shortSha(headSha)).append("`");
        if (r.duplicateInline > 0) {
            sb.append(" · 이미 단 댓글 ").append(r.duplicateInline).append("건은 다시 달지 않음");
        }
        sb.append("</sub>\n");
        sb.append(STATUS_MARKER);
        return sb.toString();
    }

    private static void details(StringBuilder sb, String title, List<Placed> items) {
        sb.append("<details><summary>").append(title).append("</summary>\n\n");
        findingTable(sb, items);
        sb.append("</details>\n\n");
    }

    private static void findingTable(StringBuilder sb, List<Placed> items) {
        sb.append("| 위치 | 종류 | 설명 |\n|---|---|---|\n");
        for (Placed p : items) {
            ReviewFinding f = p.finding();
            sb.append("| `").append(escape(p.hunk().filePath() + ":" + f.line())).append("` | ")
                    .append(escape(f.cwe() + " " + f.title())).append(" | ")
                    .append(escape(f.explanation())).append(" |\n");
        }
        sb.append('\n');
    }

    // ---------- 도우미 ----------

    static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("|", "\\|").replace("\r", " ").replace("\n", " ").replace("`", "'");
    }

    static String shortSha(String sha) {
        return sha == null ? "" : sha.substring(0, Math.min(7, sha.length()));
    }

    private static String shortHeader(String header) {
        int end = header.indexOf("@@", 2);
        return end > 0 ? header.substring(0, end + 2) : header;
    }

    private static String percent(double v) {
        return Math.round(Math.max(0, Math.min(1, v)) * 100) + "%";
    }

    private static String joinLines(List<Integer> lines) {
        return lines.stream().map(String::valueOf).collect(Collectors.joining(", "));
    }

    static String formatDuration(Duration d) {
        long s = d.toSeconds();
        return s < 60 ? s + "초" : (s / 60) + "분 " + (s % 60) + "초";
    }
}

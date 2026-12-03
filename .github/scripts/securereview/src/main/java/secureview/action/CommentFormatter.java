package secureview.action;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import secureview.action.diff.HunkFilter;
import secureview.action.review.CodeFix;
import secureview.action.review.ResultValidator.Placed;
import secureview.action.review.ReviewFinding;

/**
 * 댓글 본문 만들기. 읽는 사람은 초급 개발자라서 해요체로, 전문 용어는 풀어서 쓴다.
 * 소스 전체나 모델 응답 원문은 넣지 않는다 (설계 문서 7절). 고친 코드는 바뀌는 줄만 넣는다.
 */
public final class CommentFormatter {

    /** 진행 상황·요약 댓글을 찾는 표시. PR마다 이 댓글 하나를 계속 고쳐 쓴다. */
    public static final String STATUS_MARKER = "<!-- securereview-status -->";

    /** suggestion 블록은 댓글 범위 전체를 다시 써야 해서, 범위가 이보다 길면 버튼 대신 diff만 보여 준다 */
    static final int MAX_SUGGESTION_LINES = 30;

    private static final Pattern FINDING_MARKER = Pattern.compile("<!-- securereview-id: (\\S+) -->");

    private CommentFormatter() {
    }

    // ---------- 인라인 댓글 (Hunk 하나에 하나) ----------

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

    /**
     * Hunk 하나에 다는 댓글. 그 Hunk에서 나온 취약점을 차례로 설명하고, 고친 코드를 diff로 보여 준 뒤,
     * 가능하면 GitHub suggestion 블록으로 "한 번에 적용하기"를 붙인다.
     *
     * @param source head 파일 전체 (고친 코드를 끼워 넣을 원본)
     * @param start  댓글 범위 첫 줄 (Hunk의 첫 추가 줄)
     * @param end    댓글 범위 마지막 줄 (Hunk의 마지막 추가 줄)
     */
    public static String hunkBody(List<ReviewFinding> findings, String source, int start, int end, String headSha) {
        String[] src = source == null ? new String[0] : source.split("\r?\n", -1);
        List<ReviewFinding> sorted = findings.stream().sorted(Comparator.comparingInt(ReviewFinding::line)).toList();

        StringBuilder sb = new StringBuilder();
        sb.append("### 🔒 SecuReview: 이 변경에서 보안 문제 ").append(sorted.size()).append("건을 찾았어요\n");
        sb.append(range(start, end)).append("을 검토한 결과예요. 처음 보는 용어가 있어도 괜찮아요. 아래 설명을 차례로 읽어 보세요.\n\n");

        List<CodeFix> fixes = new ArrayList<>();
        int i = 1;
        for (ReviewFinding f : sorted) {
            sb.append("#### ").append(i++).append(". ").append(f.title()).append(" (").append(f.line()).append("번 줄)\n");
            sb.append('`').append(f.cwe()).append("` · 위험도 ").append(severityLabel(f.severity()))
                    .append(" · 확신도 ").append(percent(f.confidence())).append("\n\n");

            sb.append("**무엇이 문제인가요?**\n").append(f.explanation()).append("\n\n");
            if (LearningGuide.known(f.cwe())) {
                LearningGuide.Topic t = LearningGuide.topic(f.cwe());
                sb.append("> 💡 **").append(t.name()).append("**: ").append(t.concept()).append("\n\n");
            }

            sb.append("**어떻게 고치나요?**\n");
            if (f.suggestion() != null && !f.suggestion().isBlank()) {
                sb.append(f.suggestion()).append("\n\n");
            }
            CodeFix fix = f.fix();
            if (fix != null && fix.fitsIn(src.length)) {
                fixes.add(fix);
                sb.append(fixDiff(src, fix));
            } else {
                sb.append("_이 문제는 고친 코드를 자동으로 만들지 못했어요. 위 설명대로 직접 고쳐 보세요._\n\n");
            }
        }

        String suggestion = buildSuggestion(src, start, end, fixes);
        if (suggestion != null) {
            sb.append("---\n#### ✅ 한 번에 적용하기\n");
            sb.append("아래 **Commit suggestion** 버튼을 누르면 위에서 고친 코드가 이 변경 덩어리(")
                    .append(range(start, end)).append(")에 한 번에 반영돼요. ")
                    .append("반영한 뒤에는 꼭 빌드하고 실행해서 잘 동작하는지 확인하세요.\n\n");
            String fence = fence(suggestion);
            sb.append(fence).append("suggestion\n").append(suggestion).append('\n').append(fence).append("\n\n");
        } else if (!fixes.isEmpty()) {
            sb.append("---\n#### ✍️ 직접 반영하기\n");
            sb.append("고친 코드가 이 변경 덩어리 밖까지 이어지거나 너무 길어서 버튼으로는 적용할 수 없어요. ")
                    .append("위 diff에서 `-` 줄을 지우고 `+` 줄을 넣어 주세요.\n\n");
        }

        sb.append("<sub>자동 검토 결과예요. 판정이 틀렸다고 생각되면 이 댓글에 답글로 알려 주세요.</sub>\n");
        for (ReviewFinding f : sorted) {
            sb.append("<!-- securereview-id: ").append(findingKey(f.id(), headSha)).append(" -->\n");
        }
        return sb.toString().stripTrailing();
    }

    /** 바뀌는 줄만 보여 주는 diff. 원래 줄은 -, 고친 줄은 + */
    static String fixDiff(String[] src, CodeFix fix) {
        StringBuilder body = new StringBuilder();
        for (int l = fix.startLine(); l <= fix.endLine(); l++) {
            body.append('-').append(src[l - 1]).append('\n');
        }
        for (String line : fix.code().split("\r?\n", -1)) {
            body.append('+').append(line).append('\n');
        }
        String fence = fence(body.toString());
        return fence + "diff\n" + body + fence + "\n\n";
    }

    /**
     * 댓글 범위(start~end) 전체를 고친 코드로 바꾼 결과. GitHub suggestion 블록은 댓글 범위를 통째로 바꾸므로
     * 범위 안의 고치지 않은 줄도 그대로 다시 써 준다.
     *
     * @return 버튼으로 적용할 수 없으면 null (고친 코드 없음, 범위 밖까지 고침, 고친 곳끼리 겹침, 범위가 너무 김)
     */
    static String buildSuggestion(String[] src, int start, int end, List<CodeFix> fixes) {
        if (fixes.isEmpty() || end - start + 1 > MAX_SUGGESTION_LINES || end > src.length || start < 1) {
            return null;
        }
        List<CodeFix> ordered = fixes.stream().sorted(Comparator.comparingInt(CodeFix::startLine)).toList();
        int prevEnd = start - 1;
        for (CodeFix f : ordered) {
            if (f.startLine() < start || f.endLine() > end || f.startLine() <= prevEnd) {
                return null;
            }
            prevEnd = f.endLine();
        }
        List<String> out = new ArrayList<>();
        int l = start;
        for (CodeFix f : ordered) {
            while (l < f.startLine()) {
                out.add(src[l - 1]);
                l++;
            }
            out.add(f.code());
            l = f.endLine() + 1;
        }
        while (l <= end) {
            out.add(src[l - 1]);
            l++;
        }
        return String.join("\n", out);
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
        sb.append("<sub>이 댓글은 진행에 따라 자동으로 바뀌고, 끝나면 결과 요약으로 바뀌어요.</sub>\n");
        sb.append(STATUS_MARKER);
        return sb.toString();
    }

    public static String crashed(String message, Duration elapsed, String headSha) {
        return "## ❌ SecuReview 검토를 마치지 못했어요\n\n"
                + "이유: " + message + "\n\n"
                + "경과 " + formatDuration(elapsed) + " · 커밋 `" + shortSha(headSha) + "`\n\n"
                + "<sub>Actions 탭의 실행 로그에서 자세한 내용을 볼 수 있어요.</sub>\n"
                + STATUS_MARKER;
    }

    // ---------- 결과 요약 댓글 ----------

    public static String summary(ReviewReport r, String headSha) {
        StringBuilder sb = new StringBuilder();
        boolean problems = !r.failed.isEmpty() || r.postingError != null || r.staticProblem != null;
        sb.append(problems ? "## ⚠️ SecuReview 검토 완료 (일부 문제 있음)\n\n" : "## ✅ SecuReview 검토 완료\n\n");

        if (r.staticProblem != null) {
            sb.append("> ❗ **정적 분석 결과를 쓰지 못해서 실제 검토를 하지 못했어요**: ").append(escape(r.staticProblem))
                    .append("\n> 아래 \"문제를 찾지 못했어요\"는 **안전하다는 뜻이 아니에요**. Actions 탭의 정적 분석 단계 로그를 확인해 주세요.\n\n");
        }

        int totalTp = r.inline.size() + r.unplaced.size();
        if (r.totalHunks == 0) {
            sb.append("검토할 Java 변경이 없어요.\n\n");
        } else if (totalTp == 0 && r.failed.isEmpty() && !r.undecided.isEmpty()) {
            sb.append("확실한 보안 문제는 찾지 못했지만, **판정하지 못한 경고가 ").append(r.undecided.size())
                    .append("건** 있어요. 아래 ⚪ 목록을 열어 직접 확인해 주세요.\n\n");
        } else if (totalTp == 0 && r.failed.isEmpty()) {
            sb.append("검토한 변경에서 보안 문제를 찾지 못했어요. 👍\n\n");
        } else if (totalTp > 0) {
            sb.append("**취약점 의심 ").append(totalTp).append("건**을 찾았어요.");
            if (!r.inline.isEmpty()) {
                sb.append(" 문제가 있는 변경 덩어리마다 고친 코드를 댓글로 달았어요 (Files changed 탭).");
            }
            sb.append("\n\n처음이라면 Files changed 탭의 댓글부터 차례로 읽고, 맨 아래 **공부하면 좋은 것**도 함께 봐 주세요.\n\n");
        } else {
            sb.append("보안 문제는 찾지 못했지만, 검토하지 못한 변경이 있어요.\n\n");
        }

        sb.append("| 항목 | 수 |\n|---|---|\n");
        sb.append("| 검토한 Hunk | ").append(r.reviewedHunks).append(" / ").append(r.totalHunks).append(" |\n");
        sb.append("| 🔴 취약점 (변경 덩어리에 댓글) | ").append(r.inline.size()).append(" |\n");
        if (!r.unplaced.isEmpty()) {
            sb.append("| 🟠 취약점 (위치 확인 필요) | ").append(r.unplaced.size()).append(" |\n");
        }
        sb.append("| ⚪ 판정 불가 | ").append(r.undecided.size()).append(" |\n");
        sb.append("| 🟢 오탐 추정 | ").append(r.falsePositive.size()).append(" |\n");
        if (!r.failed.isEmpty()) {
            sb.append("| ❗ 검토 실패 | ").append(r.failed.size()).append(" |\n");
        }
        if (!r.staticTools.isEmpty()) {
            sb.append("| 정적 분석 경고 없음 (AI 검토 생략) | ").append(r.noWarningHunks).append(" |\n");
        }
        sb.append("| 건너뜀 | ").append(r.skipped.size()).append(" |\n\n");

        if (r.postingError != null) {
            sb.append("> ❗ **인라인 댓글을 달지 못했어요**: ").append(r.postingError).append("\n\n");
        }
        if (r.rateLimited) {
            sb.append("> ⏳ **외부 AI의 무료 사용 한도에 걸렸어요.** 기다렸다 다시 보냈지만, 일부 결과가 판정 불가로 남았을 수 있어요. "
                    + "잠시 뒤 커밋을 하나 더 올리면 다시 검토해요.\n\n");
        }
        if (r.budgetExhausted) {
            sb.append("> ⏱️ **시간 예산을 다 써서 일부 변경을 검토하지 못했어요.** 변경이 많으면 PR을 나눠 올려 주세요.\n\n");
        }

        if (!r.unplaced.isEmpty()) {
            sb.append("### 🟠 위치 확인이 필요한 취약점\n");
            sb.append("근거가 이번 변경 밖에 있거나 GitHub가 그 줄에 댓글을 받지 않아서, 줄 댓글 대신 여기에 적어요.\n\n");
            findingTable(sb, r.unplaced);
        }
        if (!r.failed.isEmpty()) {
            sb.append("### ❗ 검토하지 못한 변경\n");
            sb.append("아래 변경은 **안전하다는 뜻이 아니에요**. 검토 자체가 실패했어요.\n\n");
            sb.append("| 위치 | 이유 |\n|---|---|\n");
            for (ReviewReport.FailedHunk f : r.failed) {
                sb.append("| `").append(escape(f.hunk().location())).append("` | ").append(escape(f.reason())).append(" |\n");
            }
            sb.append('\n');
        }
        if (!r.undecided.isEmpty()) {
            details(sb, "⚪ 판정 불가 " + r.undecided.size() + "건 (사람이 확인해 주세요)", r.undecided);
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

        learning(sb, r);

        sb.append("<sub>");
        if (!r.staticTools.isEmpty()) {
            sb.append("정적 분석 `").append(escape(String.join(", ", r.staticTools))).append("` · ");
        }
        sb.append("검토기 `").append(escape(r.reviewerName)).append("` · 소요 ").append(formatDuration(r.elapsed))
                .append(" · 커밋 `").append(shortSha(headSha)).append("`");
        if (r.duplicateInline > 0) {
            sb.append(" · 이미 단 댓글 ").append(r.duplicateInline).append("건은 다시 달지 않음");
        }
        sb.append("</sub>\n");
        sb.append(STATUS_MARKER);
        return sb.toString();
    }

    /** 요약 맨 끝: 이번 PR에서 나온 취약점 종류별 공부거리와 앞으로의 습관 */
    static void learning(StringBuilder sb, ReviewReport r) {
        if (r.reviewedHunks == 0) {
            return;
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (List<Placed> list : List.of(r.inline, r.unplaced, r.undecided)) {
            for (Placed p : list) {
                counts.merge(p.finding().cwe(), 1, Integer::sum);
            }
        }

        Set<String> habits = new LinkedHashSet<>();
        if (!counts.isEmpty()) {
            sb.append("### 📚 이번 PR로 공부하면 좋은 것\n");
            sb.append("이번에 나온 문제와 관련된 개념이에요. 하나씩 찾아보면 다음 PR에서는 같은 문제를 미리 막을 수 있어요.\n\n");
            List<Map.Entry<String, Integer>> ordered = new ArrayList<>(counts.entrySet());
            ordered.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
            for (Map.Entry<String, Integer> e : ordered) {
                LearningGuide.Topic t = LearningGuide.topic(e.getKey());
                sb.append("#### ").append(t.name()).append(" · `").append(e.getKey()).append("` · 이번 PR에서 ")
                        .append(e.getValue()).append("건\n");
                sb.append(t.concept()).append("\n\n");
                sb.append("- **공부할 것**\n");
                for (String s : t.study()) {
                    sb.append("  - ").append(s).append('\n');
                }
                sb.append("- **참고 자료**: ");
                List<String> links = t.links().stream().map(l -> "[" + l.title() + "](" + l.url() + ")").toList();
                sb.append(String.join(" · ", links)).append("\n\n");
                habits.add(t.habit());
            }
        }

        sb.append(counts.isEmpty() ? "### 🧭 앞으로도 이렇게 해 보세요\n" : "### 🧭 앞으로 이렇게 해 보세요\n");
        for (String h : habits) {
            sb.append("- ").append(h).append('\n');
        }
        for (String g : LearningGuide.GENERAL_ADVICE) {
            sb.append("- ").append(g).append('\n');
        }
        sb.append('\n');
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

    private static String range(int start, int end) {
        return start == end ? start + "번 줄" : start + "~" + end + "번 줄";
    }

    private static String severityLabel(String severity) {
        if (severity == null) {
            return "알 수 없음";
        }
        return switch (severity.toUpperCase()) {
            case "CRITICAL" -> "🔴 매우 높음";
            case "HIGH" -> "🔴 높음";
            case "MEDIUM" -> "🟠 보통";
            case "LOW" -> "🟡 낮음";
            default -> severity;
        };
    }

    /** 내용 안의 가장 긴 ` 연속보다 긴 코드 울타리 (최소 ```) */
    private static String fence(String content) {
        int longest = 0;
        int run = 0;
        for (char c : content.toCharArray()) {
            run = c == '`' ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        return "`".repeat(Math.max(3, longest + 1));
    }

    private static String shortHeader(String header) {
        int end = header.indexOf("@@", 2);
        return end > 0 ? header.substring(0, end + 2) : header;
    }

    private static String percent(double v) {
        return Math.round(Math.max(0, Math.min(1, v)) * 100) + "%";
    }

    static String formatDuration(Duration d) {
        long s = d.toSeconds();
        return s < 60 ? s + "초" : (s / 60) + "분 " + (s % 60) + "초";
    }
}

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
import secureview.action.validation.AdoptionTracker;
import secureview.action.validation.FixChecker;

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

    /** 고친 코드·문제 위치를 보여 줄 때 앞뒤로 함께 보여 주는 기존 코드 줄 수 */
    static final int CONTEXT_LINES = 3;

    public static String hunkBody(List<ReviewFinding> findings, String source, int start, int end, String headSha) {
        return hunkBody(findings, source, start, end, headSha, null);
    }

    /**
     * Hunk 하나에 다는 댓글 (Hunk 단위 리뷰). 처음 보는 사람도 "어떤 코드를 어떻게 바꾸면 되는지"를 먼저 알 수 있게 쓴다.
     * <ol>
     *   <li>제목: 이 변경에서 고칠 곳 N곳. 2곳 이상이면 한 줄씩 짧은 목록</li>
     *   <li>고칠 곳마다: 👉 한 줄로 "이렇게 바꾸세요" → 지금 코드와 바꿀 코드(바뀌는 줄만, 앞뒤 3줄 포함)
     *       → 🧐 왜 바꿔야 하나요(짧은 설명)</li>
     *   <li>가능하면 "한 번에 적용하기"(GitHub suggestion 블록)</li>
     * </ol>
     * 용어 풀이·공부거리 같은 PR 단위 이야기는 여기 넣지 않고 PR 요약 댓글(맨 마지막에 달림)에 모은다.
     *
     * @param source   head 파일 전체 (고친 코드를 끼워 넣을 원본)
     * @param start    댓글 범위 첫 줄 (Hunk의 첫 추가 줄)
     * @param end      댓글 범위 마지막 줄 (Hunk의 마지막 추가 줄)
     * @param filePath 위치 표시에 쓰는 파일 경로 (없으면 줄 번호만)
     */
    public static String hunkBody(List<ReviewFinding> findings, String source, int start, int end, String headSha,
                                  String filePath) {
        return hunkBody(findings, source, start, end, headSha, filePath, 1, 1);
    }

    /**
     * @param part  한 Hunk를 여러 댓글로 나눴을 때 이 댓글의 순서 (1부터)
     * @param parts 한 Hunk를 나눈 댓글 수. 1이면 나누지 않은 것
     */
    public static String hunkBody(List<ReviewFinding> findings, String source, int start, int end, String headSha,
                                  String filePath, int part, int parts) {
        return hunkBody(findings, source, start, end, headSha, filePath, part, parts, Map.of());
    }

    /** @param checks 결과 id별 AI 수정안 검사 결과 (문법·Semgrep 재검사). 없으면 검사하지 않은 것으로 본다 */
    public static String hunkBody(List<ReviewFinding> findings, String source, int start, int end, String headSha,
                                  String filePath, int part, int parts, Map<String, FixChecker.Check> checks) {
        String[] src = source == null ? new String[0] : source.split("\r?\n", -1);
        List<ReviewFinding> sorted = findings.stream().sorted(Comparator.comparingInt(ReviewFinding::line)).toList();
        String file = filePath == null ? "" : "`" + fileName(filePath) + "` ";

        StringBuilder sb = new StringBuilder();
        sb.append("### 🔒 SecuReview · 이 변경에서 고칠 곳 ").append(sorted.size()).append("곳");
        if (parts > 1) {
            // 고칠 곳이 서로 멀리 떨어져 있으면 한 번에 적용하기가 바뀌는 줄만 다시 쓰도록 댓글을 나눈다
            sb.append(" <sub>(이 변경 덩어리의 댓글 ").append(part).append('/').append(parts).append(")</sub>");
        }
        sb.append("\n\n");
        if (sorted.size() > 1) {
            int n = 1;
            for (ReviewFinding f : sorted) {
                sb.append(n++).append(". ").append(f.line()).append("번 줄 · ").append(escape(shortTitle(f)))
                        .append(" · ").append(severityLabel(f.severity())).append('\n');
            }
            sb.append('\n');
        }

        List<CodeFix> fixes = new ArrayList<>();
        int i = 1;
        for (ReviewFinding f : sorted) {
            if (sorted.size() > 1) {
                sb.append("---\n\n");
            }
            sb.append("#### ").append(number(i++, sorted.size())).append(f.line()).append("번 줄 · ")
                    .append(escape(shortTitle(f))).append(" · ").append(severityLabel(f.severity())).append("\n\n");

            // 1) 무엇을 어떻게 바꾸는지 한 줄
            sb.append("**👉 이렇게 바꾸세요:** ").append(howToFix(f)).append("\n\n");

            // 2) 바꿀 코드 (바뀌는 줄만)
            CodeFix fix = f.fix() == null ? null : f.fix().trimmedAgainst(src);
            if (fix != null && fix.fitsIn(src.length)) {
                fixes.add(fix);
                sb.append(fixDiff(src, fix, file));
                FixChecker.Check check = checks.getOrDefault(f.id(), FixChecker.Check.NOT_CHECKED);
                if (check.status() == FixChecker.Status.PASSED) {
                    sb.append("<sub>✅ **자동 검사 통과**: 이 코드를 끼워 넣고 Java 문법 검사와 정적 분석(Semgrep)을 다시 돌려 봤더니, ")
                            .append("이 경고가 사라지고 새 경고도 생기지 않았어요. 그래도 반영한 뒤 빌드·실행은 꼭 해 보세요.</sub>\n\n");
                } else {
                    sb.append("<sub>⚠️ AI가 만든 코드예요. 아직 빌드로 확인하지 않았으니, 반영한 뒤 꼭 빌드하고 실행해 보세요.</sub>\n\n");
                }
            } else if (f.line() >= 1 && f.line() <= src.length) {
                sb.append(problemSnippet(src, f.line(), f.endLine(), file));
                FixChecker.Check check = checks.getOrDefault(f.id(), FixChecker.Check.NOT_CHECKED);
                if (check.status() == FixChecker.Status.FAILED) {
                    sb.append("<sub>🚫 AI가 고친 코드를 만들었지만 자동 검사(Java 문법·정적 분석 재검사)를 통과하지 못해 숨겼어요 (")
                            .append(escape(check.reason())).append("). 위 설명대로 `◀ 여기` 줄을 직접 고쳐 주세요.</sub>\n\n");
                } else {
                    sb.append("<sub>고친 코드는 자동으로 만들지 못했어요. 위 설명대로 `◀ 여기` 줄을 직접 고쳐 주세요.</sub>\n\n");
                }
            }

            // 3) 왜 바꿔야 하는지 (짧게)
            if (f.explanation() != null && !f.explanation().isBlank()) {
                sb.append("**🧐 왜 바꿔야 하나요?** ").append(oneParagraph(f.explanation())).append("\n\n");
            }
        }

        String suggestion = buildSuggestion(src, start, end, fixes);
        if (suggestion != null) {
            sb.append("---\n\n#### ✅ 한 번에 적용하기\n");
            sb.append("**Commit suggestion** 버튼을 누르면 위의 바꿀 코드가 ").append(range(start, end))
                    .append("에 한꺼번에 들어가요.\n\n");
            String fence = fence(suggestion);
            sb.append(fence).append("suggestion\n").append(suggestion).append('\n').append(fence).append("\n\n");
        } else if (!fixes.isEmpty()) {
            sb.append("<sub>바꿀 코드가 이 변경 덩어리 밖까지 이어지거나 길어서 버튼으로는 적용할 수 없어요. ")
                    .append("위 코드에서 `-` 줄을 지우고 `+` 줄을 넣어 주세요.</sub>\n\n");
        }

        sb.append("<sub>🤖 자동 검토 결과예요. 판정이 틀렸다면 이 댓글에 답글로 알려 주세요. ")
                .append("이번 PR 전체 리뷰와 공부할 거리는 PR 대화 탭 맨 아래 SecuReview 요약에 있어요.</sub>\n");
        for (ReviewFinding f : sorted) {
            sb.append("<!-- securereview-id: ").append(findingKey(f.id(), headSha)).append(" -->\n");
        }
        return sb.toString().stripTrailing();
    }

    /**
     * 인라인 댓글이 감쌀 줄 범위. 결과 줄과 (바뀌는 줄만 남긴) 고친 코드 범위를 모두 덮는 가장 작은 범위를
     * Hunk의 첫 추가 줄~마지막 추가 줄 안으로 자른다. GitHub는 diff 안의 줄에만 댓글을 받기 때문이다.
     *
     * @return {시작 줄, 끝 줄}
     */
    public static int[] focusRange(List<ReviewFinding> findings, String source, int hunkStart, int hunkEnd) {
        String[] src = source == null ? new String[0] : source.split("\r?\n", -1);
        int lo = Integer.MAX_VALUE;
        int hi = Integer.MIN_VALUE;
        for (ReviewFinding f : findings) {
            lo = Math.min(lo, f.line());
            hi = Math.max(hi, Math.max(f.line(), f.endLine()));
            CodeFix fix = f.fix() == null ? null : f.fix().trimmedAgainst(src);
            if (fix != null && fix.fitsIn(src.length)) {
                // 넣기만 하는 수정은 넣을 자리 바로 앞 줄까지 덮어야 suggestion으로 표현할 수 있다
                lo = Math.min(lo, fix.isInsertion() ? fix.startLine() - 1 : fix.startLine());
                hi = Math.max(hi, fix.isInsertion() ? fix.startLine() - 1 : fix.endLine());
            }
        }
        if (lo == Integer.MAX_VALUE) {
            return new int[] {hunkStart, hunkEnd};
        }
        int start = Math.max(hunkStart, Math.min(lo, hunkEnd));
        int end = Math.min(hunkEnd, Math.max(hi, start));
        return new int[] {start, end};
    }

    /** 고칠 곳 사이에 이 줄 수보다 많은 안 바뀌는 줄이 끼면 댓글을 나눈다 */
    static final int SPLIT_GAP_LINES = 2;

    /**
     * 한 Hunk의 결과를 댓글 단위로 묶는다. 결과마다 "문제 줄 + 바뀌는 줄" 범위를 구하고, 범위 사이가
     * {@link #SPLIT_GAP_LINES}줄 이하로 가까운 것끼리만 한 댓글에 넣는다. 멀리 떨어진 고칠 곳을 한 댓글에 넣으면
     * 한 번에 적용하기가 그 사이의 안 바뀌는 코드까지 통째로 다시 써서 길고 읽기 어려워지기 때문이다.
     */
    public static List<List<ReviewFinding>> groupByFix(List<ReviewFinding> findings, String source) {
        String[] src = source == null ? new String[0] : source.split("\r?\n", -1);
        record Span(ReviewFinding f, int from, int to) {
        }
        List<Span> spans = new ArrayList<>();
        for (ReviewFinding f : findings) {
            int from = f.line();
            int to = Math.max(f.line(), f.endLine());
            CodeFix fix = f.fix() == null ? null : f.fix().trimmedAgainst(src);
            if (fix != null && fix.fitsIn(src.length)) {
                from = Math.min(from, fix.isInsertion() ? fix.startLine() - 1 : fix.startLine());
                to = Math.max(to, fix.isInsertion() ? fix.startLine() - 1 : fix.endLine());
            }
            spans.add(new Span(f, from, to));
        }
        spans.sort(Comparator.comparingInt(Span::from).thenComparingInt(sp -> sp.f().line()));
        List<List<ReviewFinding>> groups = new ArrayList<>();
        int groupEnd = Integer.MIN_VALUE;
        for (Span sp : spans) {
            if (groups.isEmpty() || sp.from() > groupEnd + SPLIT_GAP_LINES + 1) {
                groups.add(new ArrayList<>());
                groupEnd = sp.to();
            } else {
                groupEnd = Math.max(groupEnd, sp.to());
            }
            groups.get(groups.size() - 1).add(sp.f());
        }
        return groups;
    }

    /** 검토기가 고치는 방법을 주지 않았을 때 쓰는 취약점별 기본 안내 (한 줄) */
    private static final Map<String, String> DEFAULT_FIX = Map.of(
            "CWE-89", "SQL을 문자열 `+`로 잇지 말고, `PreparedStatement`의 `?` 자리에 값을 따로 넣으세요.",
            "CWE-78", "명령을 문자열 하나로 만들지 말고, `ProcessBuilder`에 명령과 인자를 하나씩 나눠 넘기세요.",
            "CWE-22", "받은 파일 이름을 그대로 경로에 쓰지 말고, 정해 둔 폴더 안을 가리키는지 확인한 뒤 쓰세요.",
            "CWE-79", "받은 값을 HTML에 그대로 쓰지 말고, 화면에 내보내기 전에 HTML 이스케이프하세요.",
            "CWE-798", "비밀번호·키를 코드에 직접 적지 말고, 환경 변수나 비밀값 저장소에서 읽어 오세요.");

    private static String howToFix(ReviewFinding f) {
        if (f.suggestion() != null && !f.suggestion().isBlank()) {
            return oneParagraph(f.suggestion());
        }
        return DEFAULT_FIX.getOrDefault(f.cwe(), "아래 `◀ 여기` 줄에서 바깥 입력이 그대로 쓰이지 않게 고쳐 주세요.");
    }

    static String fixDiff(String[] src, CodeFix fix) {
        return fixDiff(src, fix, "");
    }

    /**
     * 지금 코드와 바꿀 코드를 한 블록에 보여 준다. 앞뒤로 기존 코드 3줄을 함께 넣어서 "정확히 어디"인지 보이게 한다.
     * 줄 앞의 번호는 파일의 줄 번호다. {@code -} 지울 줄, {@code +} 넣을 줄, 공백은 그대로 두는 줄.
     * 새로 넣기만 하는 경우({@link CodeFix#isInsertion()})에는 {@code -} 줄 없이 앞뒤 기존 코드 사이에 {@code +} 줄만 나온다.
     */
    static String fixDiff(String[] src, CodeFix fix, String file) {
        int from = Math.max(1, fix.startLine() - CONTEXT_LINES);
        int lastOld = fix.isInsertion() ? fix.startLine() - 1 : fix.endLine();
        int to = Math.min(src.length, lastOld + CONTEXT_LINES);
        int width = String.valueOf(to).length();

        StringBuilder body = new StringBuilder();
        for (int l = from; l < fix.startLine(); l++) {
            body.append(numbered(' ', l, width, src[l - 1]));
        }
        if (!fix.isInsertion()) {
            for (int l = fix.startLine(); l <= fix.endLine(); l++) {
                body.append(numbered('-', l, width, src[l - 1]));
            }
        }
        for (String line : fix.code().split("\r?\n", -1)) {
            body.append('+').append(' ').append(" ".repeat(width)).append(" │ ").append(line).append('\n');
        }
        for (int l = lastOld + 1; l <= to; l++) {
            body.append(numbered(' ', l, width, src[l - 1]));
        }

        String where = fix.isInsertion()
                ? (fix.startLine() - 1 < 1 ? "1번 줄 앞에 새로 추가"
                        : (fix.startLine() - 1) + "번 줄과 " + fix.startLine() + "번 줄 사이에 새로 추가")
                : range(fix.startLine(), fix.endLine()) + "을 바꾸기";
        String fence = fence(body.toString());
        return "📍 " + file + where + " &nbsp;·&nbsp; `-` 지금 코드 → `+` 바꿀 코드\n\n"
                + fence + "diff\n" + body + fence + "\n\n";
    }

    /** 고친 코드가 없을 때: 문제가 있는 줄을 앞뒤 3줄과 함께 보여 주고 그 줄에 표시를 붙인다 */
    static String problemSnippet(String[] src, int line, int endLine, String file) {
        int last = Math.max(line, Math.min(endLine, src.length));
        int from = Math.max(1, line - CONTEXT_LINES);
        int to = Math.min(src.length, last + CONTEXT_LINES);
        int width = String.valueOf(to).length();
        StringBuilder body = new StringBuilder();
        for (int l = from; l <= to; l++) {
            boolean bad = l >= line && l <= last;
            body.append(bad ? '!' : ' ').append(' ').append(pad(l, width)).append(" │ ").append(src[l - 1])
                    .append(bad && l == line ? "    ◀ 여기" : "").append('\n');
        }
        String fence = fence(body.toString());
        return "📍 " + file + range(line, last) + "의 지금 코드\n\n" + fence + "diff\n" + body + fence + "\n\n";
    }

    private static String numbered(char mark, int line, int width, String code) {
        return mark + " " + pad(line, width) + " │ " + code + "\n";
    }

    private static String pad(int n, int width) {
        String s = String.valueOf(n);
        return " ".repeat(Math.max(0, width - s.length())) + s;
    }

    private static String number(int i, int total) {
        if (total <= 1) {
            return "";
        }
        String[] circled = {"1️⃣ ", "2️⃣ ", "3️⃣ ", "4️⃣ ", "5️⃣ ", "6️⃣ ", "7️⃣ ", "8️⃣ ", "9️⃣ "};
        return i <= circled.length ? circled[i - 1] : i + ". ";
    }

    /** "SQL 삽입 가능성" 같은 제목. 비어 있으면 CWE 이름 */
    private static String shortTitle(ReviewFinding f) {
        if (f.title() != null && !f.title().isBlank()) {
            return f.title();
        }
        return LearningGuide.known(f.cwe()) ? LearningGuide.topic(f.cwe()).name() : f.cwe();
    }

    /** 줄바꿈이 섞인 설명을 한 문단으로 (표·제목 모양이 깨지지 않게) */
    private static String oneParagraph(String s) {
        return s == null ? "" : s.strip().replaceAll("\\s*\\R\\s*", " ");
    }

    private static String fileName(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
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

    /**
     * PR 대화 탭의 결과 요약 (PR 단위 리뷰). 변경 덩어리 댓글(Hunk 단위 리뷰)보다 뒤에 달린다.
     * 순서: 한 줄 결론 → 고칠 곳 한눈에 보기(바꿀 코드는 Hunk 댓글로 안내) → 주의할 점
     * → 이번 PR로 공부하면 좋은 것·앞으로의 습관 → 판정 불가·오탐·통계(접어 둠)
     */
    public static String summary(ReviewReport r, String headSha) {
        StringBuilder sb = new StringBuilder();
        boolean problems = !r.failed.isEmpty() || r.postingError != null || r.staticProblem != null;
        int totalTp = r.inline.size() + r.unplaced.size();
        String icon = problems ? "⚠️" : totalTp > 0 ? "🔴" : "✅";
        sb.append("## ").append(icon).append(" SecuReview 검토 결과\n\n");

        if (r.staticProblem != null) {
            sb.append("> ❗ **정적 분석 결과를 쓰지 못해서 실제 검토를 하지 못했어요**: ").append(escape(r.staticProblem))
                    .append("\n> 아래 \"문제를 찾지 못했어요\"는 **안전하다는 뜻이 아니에요**. Actions 탭의 정적 분석 단계 로그를 확인해 주세요.\n\n");
        }

        // 1) 한 줄 결론과 "고칠 코드는 Hunk 댓글에 있다"는 안내
        if (r.totalHunks == 0) {
            sb.append("검토할 Java 변경이 없어요.\n\n");
        } else if (totalTp > 0) {
            sb.append("이번 PR에서 **고칠 곳 ").append(totalTp).append("곳**을 찾았어요.");
            if (!r.inline.isEmpty()) {
                sb.append(" 어떤 코드를 어떻게 바꾸면 되는지는 **Files changed** 탭의 변경 덩어리 댓글에 달아 두었어요.");
                long withoutCode = r.inline.stream().filter(p -> !hasCode(r, p)).count();
                if (withoutCode > 0) {
                    sb.append(" 그중 ").append(withoutCode).append("곳은 고친 코드 없이 설명만 있어요.");
                }
            }
            sb.append(" 이 댓글은 PR 전체를 보고 정리한 리뷰예요.\n\n");
        } else if (r.failed.isEmpty() && !r.undecided.isEmpty()) {
            sb.append("확실한 보안 문제는 찾지 못했지만, **판정하지 못한 경고가 ").append(r.undecided.size())
                    .append("건** 있어요. 아래 ⚪ 목록을 열어 직접 확인해 주세요.\n\n");
        } else if (r.failed.isEmpty()) {
            sb.append("검토한 변경에서 보안 문제를 찾지 못했어요. 👍\n\n");
        } else {
            sb.append("보안 문제는 찾지 못했지만, 검토하지 못한 변경이 있어요.\n\n");
        }

        // 1-1) 반영률: 지난 리뷰에서 알려 준 곳을 이번 커밋에서 얼마나 고쳤는지
        adoption(sb, r);

        // 2) 고칠 곳 한눈에 보기 (Hunk 댓글로 가는 목록)
        if (totalTp > 0) {
            sb.append("### 🔴 고칠 곳 한눈에 보기\n\n");
            int n = 1;
            for (Placed p : r.inline) {
                findingLine(sb, n++, p, hasCode(r, p) ? "변경 덩어리 댓글에 바꿀 코드가 있어요"
                        : "변경 덩어리 댓글에 고치는 방법 설명이 있어요");
            }
            for (Placed p : r.unplaced) {
                findingLine(sb, n++, p, "줄 댓글을 달지 못해 아래 🟠에 적었어요");
            }
            sb.append('\n');
        }

        // 3) 주의할 점
        if (r.postingError != null) {
            sb.append("> ❗ **줄 댓글을 달지 못했어요**: ").append(r.postingError).append("\n\n");
        }
        if (r.rateLimited) {
            sb.append("> ⏳ **외부 AI의 무료 사용 한도에 걸렸어요.** 기다렸다 다시 보냈지만, 일부 결과가 판정 불가로 남았을 수 있어요. "
                    + "잠시 뒤 커밋을 하나 더 올리면 다시 검토해요.\n\n");
        }
        if (r.budgetExhausted) {
            sb.append("> ⏱️ **시간 예산을 다 써서 일부 변경을 검토하지 못했어요.** 변경이 많으면 PR을 나눠 올려 주세요.\n\n");
        }
        if (!r.unplaced.isEmpty()) {
            sb.append("### 🟠 줄 댓글을 달지 못한 문제\n");
            sb.append("근거가 이번 변경 밖에 있거나 GitHub가 그 줄에 댓글을 받지 않아서, 여기에 적어요.\n\n");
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

        // 4) PR 단위 리뷰: 이번 PR로 공부하면 좋은 것, 앞으로의 습관
        learning(sb, r);

        // 5) 나머지(판정 불가·오탐·통계)는 맨 아래에 접어 둔다
        if (!r.undecided.isEmpty()) {
            details(sb, "⚪ 판정 불가 " + r.undecided.size() + "건 (사람이 확인해 주세요)", r.undecided);
        }
        if (!r.falsePositive.isEmpty()) {
            details(sb, "🟢 오탐 추정 " + r.falsePositive.size() + "건 (문제 아님으로 판단)", r.falsePositive);
        }
        sb.append("<details><summary>📊 검토 통계</summary>\n\n");
        sb.append("| 항목 | 수 |\n|---|---|\n");
        sb.append("| 검토한 변경 덩어리(Hunk) | ").append(r.reviewedHunks).append(" / ").append(r.totalHunks).append(" |\n");
        sb.append("| 🔴 문제 (줄 댓글) | ").append(r.inline.size()).append(" |\n");
        if (r.fixCheckEnabled) {
            sb.append("| ✅ 자동 검사 통과한 수정안 | ").append(r.fixesPassed).append(" |\n");
            sb.append("| 🚫 자동 검사 실패로 숨긴 수정안 | ").append(r.fixesHidden).append(" |\n");
        }
        if (!r.unplaced.isEmpty()) {
            sb.append("| 🟠 문제 (줄 댓글 못 담) | ").append(r.unplaced.size()).append(" |\n");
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
        if (!r.skipped.isEmpty()) {
            sb.append("**건너뛴 변경**\n\n| 위치 | 이유 |\n|---|---|\n");
            for (HunkFilter.Skipped s : r.skipped) {
                String where = s.header() == null ? s.filePath() + " (파일 전체)" : s.filePath() + " " + shortHeader(s.header());
                sb.append("| `").append(escape(where)).append("` | ").append(escape(s.reason())).append(" |\n");
            }
            sb.append('\n');
        }
        sb.append("</details>\n\n");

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
        if (!r.adoptionMarkers.isEmpty()) {
            sb.append(r.adoptionMarkers).append('\n');
        }
        sb.append(STATUS_MARKER);
        return sb.toString();
    }

    /** 반영률 한 덩어리. 지난 리뷰가 없거나 비교할 수 없으면 아무것도 쓰지 않는다 */
    private static void adoption(StringBuilder sb, ReviewReport r) {
        AdoptionTracker.Outcome a = r.adoption;
        if (a == null || a.proposed() == 0) {
            return;
        }
        String prev = a.previousCommit().length() > 7 ? a.previousCommit().substring(0, 7) : a.previousCommit();
        sb.append("### 📈 지난 리뷰 반영률\n\n");
        sb.append("지난 커밋 `").append(prev).append("`에서 알려 드린 고칠 곳 ").append(a.proposed()).append("곳 중 ");
        if (a.resolved() + a.remaining() == 0) {
            sb.append("이번 커밋에서 확인할 수 있는 곳이 없었어요.");
        } else if (a.resolved() == 0) {
            sb.append("**아직 고친 곳이 없어요.** 줄 댓글의 바꿀 코드를 참고해 하나씩 고쳐 보세요.");
        } else if (a.remaining() == 0) {
            sb.append("**").append(a.resolved()).append("곳을 모두 고쳤어요! 🎉**");
        } else {
            sb.append("**").append(a.resolved()).append("곳을 고쳤어요 (반영률 ")
                    .append(Math.round(a.rate())).append("%)**.");
            sb.append(" 남은 ").append(a.remaining()).append("곳은 아래 목록과 줄 댓글을 다시 봐 주세요.");
        }
        if (a.unknown() > 0) {
            sb.append(" (").append(a.unknown()).append("곳은 파일이 이번 PR에서 빠져 확인하지 못했어요)");
        }
        sb.append("\n\n<sub>정적 분석(Semgrep)으로 같은 경고가 이번 커밋에도 남아 있는지 비교한 결과예요.</sub>\n\n");
    }

    /** 댓글에 고친 코드가 실제로 있는지. AI가 만들지 못했거나 자동 검사에서 떨어져 숨긴 것은 없는 것으로 본다 */
    private static boolean hasCode(ReviewReport r, Placed p) {
        FixChecker.Check check = r.fixChecks.get(p.finding().id());
        return p.finding().fix() != null && (check == null || check.status() != FixChecker.Status.FAILED);
    }

    private static void findingLine(StringBuilder sb, int n, Placed p, String where) {
        ReviewFinding f = p.finding();
        sb.append(n).append(". `").append(escape(fileName(p.hunk().filePath()))).append("` ").append(f.line())
                .append("번 줄 · ").append(escape(shortTitle(f))).append(" · ").append(severityLabel(f.severity()))
                .append(" — ").append(where).append('\n');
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
            sb.append("---\n\n### 📚 이번 PR로 공부하면 좋은 것\n");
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

    static String formatDuration(Duration d) {
        long s = d.toSeconds();
        return s < 60 ? s + "초" : (s / 60) + "분 " + (s % 60) + "초";
    }
}

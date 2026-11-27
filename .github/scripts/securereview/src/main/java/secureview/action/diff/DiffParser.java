package secureview.action.diff;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * GitHub PR의 Unified Diff를 파일과 Hunk로 나눈다.
 * 새 파일 기준 줄 번호를 정확히 계산하는 것이 핵심이다 (인라인 댓글 위치가 여기서 정해진다).
 */
public final class DiffParser {

    private static final Pattern HUNK_HEADER =
            Pattern.compile("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@.*$");

    public List<FileDiff> parse(String diff) {
        List<FileDiff> files = new ArrayList<>();
        FileBuilder file = null;
        HunkBuilder hunk = null;

        for (String line : diff.split("\r?\n", -1)) {
            if (line.startsWith("diff --git ")) {
                if (file != null) {
                    file.close(hunk);
                    files.add(file.build());
                }
                file = new FileBuilder(pathFromDiffGit(line));
                hunk = null;
                continue;
            }
            if (file == null) {
                continue;
            }

            Matcher m = HUNK_HEADER.matcher(line);
            if (m.matches()) {
                file.close(hunk);
                hunk = new HunkBuilder(file.path, line,
                        Integer.parseInt(m.group(1)), count(m.group(2)),
                        Integer.parseInt(m.group(3)), count(m.group(4)));
                continue;
            }

            if (hunk == null) {
                // 파일 머리말 구역
                if (line.equals("--- /dev/null")) {
                    file.newFile = true;
                } else if (line.startsWith("+++ ")) {
                    String p = line.substring(4).trim();
                    if (p.equals("/dev/null")) {
                        file.deleted = true;
                    } else {
                        file.path = stripPrefix(p);
                    }
                } else if (line.startsWith("new file mode")) {
                    file.newFile = true;
                } else if (line.startsWith("deleted file mode")) {
                    file.deleted = true;
                } else if (line.startsWith("Binary files ") || line.startsWith("GIT binary patch")) {
                    file.binary = true;
                }
                continue;
            }

            // Hunk 본문
            if (line.startsWith("\\")) {
                continue; // "\ No newline at end of file"
            }
            hunk.accept(line);
            if (hunk.finished()) {
                file.close(hunk);
                hunk = null;
            }
        }
        if (file != null) {
            file.close(hunk);
            files.add(file.build());
        }
        return files;
    }

    private static int count(String group) {
        return group == null ? 1 : Integer.parseInt(group);
    }

    private static String pathFromDiffGit(String line) {
        int idx = line.lastIndexOf(" b/");
        return idx >= 0 ? line.substring(idx + 3) : line.substring("diff --git ".length());
    }

    private static String stripPrefix(String p) {
        return p.startsWith("b/") ? p.substring(2) : p;
    }

    static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class FileBuilder {
        String path;
        boolean newFile;
        boolean deleted;
        boolean binary;
        final List<Hunk> hunks = new ArrayList<>();

        FileBuilder(String path) {
            this.path = path;
        }

        void close(HunkBuilder h) {
            if (h != null && !h.closed) {
                h.closed = true;
                hunks.add(h.build());
            }
        }

        FileDiff build() {
            return new FileDiff(path, newFile, deleted, binary, hunks);
        }
    }

    private static final class HunkBuilder {
        final String path;
        final String header;
        final int oldStart;
        final int oldCount;
        final int newStart;
        final int newCount;
        final List<AddedLine> added = new ArrayList<>();
        final StringBuilder patch = new StringBuilder();
        int removed;
        int oldRemaining;
        int newRemaining;
        int nextNewLine;
        boolean closed;

        HunkBuilder(String path, String header, int oldStart, int oldCount, int newStart, int newCount) {
            this.path = path;
            this.header = header;
            this.oldStart = oldStart;
            this.oldCount = oldCount;
            this.newStart = newStart;
            this.newCount = newCount;
            this.oldRemaining = oldCount;
            this.newRemaining = newCount;
            this.nextNewLine = newStart;
        }

        void accept(String line) {
            if (patch.length() > 0) {
                patch.append('\n');
            }
            patch.append(line);
            if (line.startsWith("+")) {
                added.add(new AddedLine(nextNewLine++, line.substring(1)));
                newRemaining--;
            } else if (line.startsWith("-")) {
                removed++;
                oldRemaining--;
            } else {
                // " " 문맥 줄. 끝 공백을 지운 도구 때문에 빈 줄("")로 올 수도 있다
                nextNewLine++;
                oldRemaining--;
                newRemaining--;
            }
        }

        boolean finished() {
            return oldRemaining <= 0 && newRemaining <= 0;
        }

        Hunk build() {
            String body = patch.toString();
            String id = sha256(path + "\n" + header + "\n" + body);
            return new Hunk(id, path, header, oldStart, oldCount, newStart, newCount, added, removed, body);
        }
    }
}

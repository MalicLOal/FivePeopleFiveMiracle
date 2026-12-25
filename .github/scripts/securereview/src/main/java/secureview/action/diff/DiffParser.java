package secureview.action.diff;

import java.io.ByteArrayOutputStream;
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
                    String p = unquote(line.substring(4).trim());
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
        int quoted = line.lastIndexOf(" \"b/");
        if (quoted >= 0) {
            return stripPrefix(unquote(line.substring(quoted + 1).trim()));
        }
        int idx = line.lastIndexOf(" b/");
        return idx >= 0 ? line.substring(idx + 3) : line.substring("diff --git ".length());
    }

    private static String stripPrefix(String p) {
        return p.startsWith("b/") ? p.substring(2) : p;
    }

    /** git은 한글 같은 이름을 "b/\\355\\232..."(UTF-8 바이트의 8진수)로 바꾸고 따옴표로 감싼다. 원래 이름으로 되돌린다 */
    private static String unquote(String p) {
        if (p.length() < 2 || !p.startsWith("\"") || !p.endsWith("\"")) {
            return p;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = p.substring(1, p.length() - 1).getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < b.length; i++) {
            if (b[i] != '\\' || i + 1 >= b.length) {
                out.write(b[i]);
            } else if (b[i + 1] >= '0' && b[i + 1] <= '3' && i + 3 < b.length) {
                out.write((b[i + 1] - '0') * 64 + (b[i + 2] - '0') * 8 + (b[i + 3] - '0'));
                i += 3;
            } else {
                i++;
                out.write(b[i] == 't' ? '\t' : b[i] == 'n' ? '\n' : b[i]);
            }
        }
        return out.toString(StandardCharsets.UTF_8);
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

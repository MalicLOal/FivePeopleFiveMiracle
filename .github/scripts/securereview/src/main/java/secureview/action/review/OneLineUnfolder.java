package secureview.action.review;

/**
 * LLM이 고친 함수를 한 줄로 뭉쳐 보내는 경우(예: {@code public void f() { a(); if (x) { b(); } return c; }})를
 * 사람이 읽을 수 있는 여러 줄로 펼친다.
 *
 * <p>규칙은 일부러 단순하게 둔다. 괄호 () 밖의 {@code {}, {@code ;}, {@code }}에서만 줄을 나누고,
 * 문자열·문자 상수 안은 건드리지 않는다. 한 단계마다 4칸 들여쓴다.
 * 짧은 줄, {@code //} 주석이 든 줄, 텍스트 블록({@code """})이 든 줄은 그대로 둔다(잘못 나누면 코드가 바뀌므로).
 */
final class OneLineUnfolder {

    /** 이보다 짧은 줄은 사람이 읽기에 충분하다고 보고 그대로 둔다 */
    static final int MIN_LENGTH = 100;

    private OneLineUnfolder() {
    }

    static String unfold(String code) {
        if (code == null || code.isEmpty()) {
            return code;
        }
        String[] lines = code.split("\r?\n", -1);
        StringBuilder out = new StringBuilder();
        boolean changed = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String unfolded = shouldUnfold(line) ? unfoldLine(line) : null;
            if (unfolded != null && !unfolded.equals(line)) {
                changed = true;
                out.append(unfolded);
            } else {
                out.append(line);
            }
            if (i < lines.length - 1) {
                out.append('\n');
            }
        }
        return changed ? out.toString() : code;
    }

    private static boolean shouldUnfold(String line) {
        String t = line.strip();
        if (t.length() < MIN_LENGTH || t.contains("\"\"\"") || t.startsWith("*") || t.startsWith("/*")) {
            return false;
        }
        // 나눌 곳이 두 군데 이상 있어야 의미가 있다
        int marks = 0;
        for (char c : t.toCharArray()) {
            if (c == '{' || c == ';') {
                marks++;
            }
        }
        return marks >= 2;
    }

    /** 한 줄을 펼친다. 해석이 이상하면(괄호 짝이 안 맞음, // 주석) null */
    private static String unfoldLine(String line) {
        String base = line.substring(0, line.length() - line.stripLeading().length());
        String t = line.strip();
        StringBuilder out = new StringBuilder();
        StringBuilder cur = new StringBuilder();
        int depth = 0;
        int paren = 0;
        char quote = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (quote != 0) {
                cur.append(c);
                if (c == '\\' && i + 1 < t.length()) {
                    cur.append(t.charAt(++i));
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                quote = c;
                cur.append(c);
                continue;
            }
            if (c == '/' && i + 1 < t.length() && (t.charAt(i + 1) == '/' || t.charAt(i + 1) == '*')) {
                return null; // 주석이 섞이면 나누다 코드를 망칠 수 있다
            }
            if (c == '(') {
                paren++;
            } else if (c == ')') {
                paren--;
                if (paren < 0) {
                    return null;
                }
            }
            if (paren > 0) {
                cur.append(c);
                continue;
            }
            if (c == '{') {
                cur.append('{');
                emit(out, base, depth, cur);
                depth++;
            } else if (c == ';') {
                cur.append(';');
                emit(out, base, depth, cur);
            } else if (c == '}') {
                emit(out, base, depth, cur);
                depth--;
                if (depth < 0) {
                    return null;
                }
                cur.append('}');
                // "} else {", "} catch (...) {", "});" 처럼 이어지는 것은 같은 줄에 둔다
                String rest = t.substring(i + 1).stripLeading();
                if (!(rest.startsWith("else") || rest.startsWith("catch") || rest.startsWith("finally")
                        || rest.startsWith(")") || rest.startsWith(";") || rest.startsWith(","))) {
                    emit(out, base, depth, cur);
                }
            } else if (c == ' ' && cur.isEmpty()) {
                // 줄 맨 앞 공백은 버린다 (들여쓰기는 emit이 붙인다)
            } else {
                cur.append(c);
            }
        }
        if (quote != 0 || paren != 0 || depth != 0) {
            return null;
        }
        emit(out, base, depth, cur);
        String result = out.toString();
        return result.endsWith("\n") ? result.substring(0, result.length() - 1) : result;
    }

    private static void emit(StringBuilder out, String base, int depth, StringBuilder cur) {
        String text = cur.toString().strip();
        cur.setLength(0);
        if (text.isEmpty()) {
            return;
        }
        out.append(base).append("    ".repeat(Math.max(0, depth))).append(text).append('\n');
    }
}

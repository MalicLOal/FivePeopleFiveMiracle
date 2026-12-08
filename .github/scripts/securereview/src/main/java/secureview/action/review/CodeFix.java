package secureview.action.review;

/**
 * 바로 반영할 수 있는 고친 코드. head 파일의 startLine~endLine 줄을 code로 바꾼다.
 *
 * <p>인라인 댓글의 GitHub suggestion 블록(Commit suggestion 버튼)과 diff 미리보기에 쓰인다.
 *
 * <p><b>새로 넣기만 할 때</b>(지우는 줄 없음)는 {@code endLine = startLine - 1}로 둔다.
 * 그러면 code가 startLine번 줄 바로 앞(= startLine-1번 줄 뒤)에 들어간다.
 * 예: 20번 줄과 21번 줄 사이에 넣기 → startLine 21, endLine 20
 *
 * @param startLine 바꿀 첫 줄 (head 기준 새 파일 줄 번호)
 * @param endLine   바꿀 마지막 줄 (포함). 새로 넣기만 하면 startLine - 1
 * @param code      그 줄들을 대신할 코드. 들여쓰기까지 그대로 넣는다. 여러 줄이면 \n으로 구분
 */
public record CodeFix(int startLine, int endLine, String code) {

    /** 지우는 줄 없이 새로 넣기만 하는지 */
    public boolean isInsertion() {
        return endLine == startLine - 1;
    }

    /**
     * 앞뒤로 원래 코드와 똑같은 줄을 잘라 낸, 실제로 바뀌는 줄만 남긴 수정안.
     * LLM 서버는 경고가 든 함수 전체를 다시 써서 보내므로, 그대로 보여 주면 바뀌지 않은 줄까지 모두 {@code -}/{@code +}로 나와
     * "어디를 어떻게 바꾸는지"가 안 보인다. 줄 끝 공백 차이는 같은 줄로 본다.
     *
     * @param src head 파일의 줄들
     * @return 잘라 낸 수정안. 파일 범위를 벗어나면 그대로, 바뀌는 줄이 하나도 없으면 null
     */
    public CodeFix trimmedAgainst(String[] src) {
        String unfolded = OneLineUnfolder.unfold(code);
        if (!fitsIn(src.length) || isInsertion()) {
            return unfolded == null || unfolded.equals(code) ? this : new CodeFix(startLine, endLine, unfolded);
        }
        String[] neu = reindent(src, unfolded.split("\r?\n", -1));
        int oldFrom = startLine;
        int oldTo = endLine;
        int newFrom = 0;
        int newTo = neu.length - 1;
        while (oldFrom <= oldTo && newFrom <= newTo && same(src[oldFrom - 1], neu[newFrom])) {
            oldFrom++;
            newFrom++;
        }
        while (oldTo >= oldFrom && newTo >= newFrom && same(src[oldTo - 1], neu[newTo])) {
            oldTo--;
            newTo--;
        }
        if (oldFrom > oldTo && newFrom > newTo) {
            return null;
        }
        String kept = newFrom > newTo ? "" : String.join("\n", java.util.Arrays.copyOfRange(neu, newFrom, newTo + 1));
        if (oldFrom > oldTo) {
            // 지우는 줄 없이 넣기만 하는 경우: oldFrom번 줄 바로 앞에 들어간다
            return new CodeFix(oldFrom, oldFrom - 1, kept);
        }
        if (newFrom > newTo) {
            // 넣는 줄 없이 지우기만 하는 경우는 보여 주기 어려우므로 원래 수정안을 그대로 둔다
            return this;
        }
        return new CodeFix(oldFrom, oldTo, kept);
    }

    /**
     * LLM은 고친 함수를 맨 앞 칸부터 쓰는 일이 많다. 그대로 넣으면 들여쓰기가 깨지고, 안 바뀐 줄도 바뀐 줄로 보인다.
     * 원래 범위의 첫 코드 줄과 고친 코드의 첫 코드 줄의 들여쓰기를 비교해, 모자란 만큼 모든 줄 앞에 채워 넣는다.
     * 고친 코드 안의 상대적인 들여쓰기(함수 몸통이 한 단계 더 들어간 것 등)는 그대로 둔다.
     */
    private String[] reindent(String[] src, String[] neu) {
        String origIndent = null;
        for (int l = startLine; l <= endLine && origIndent == null; l++) {
            if (!src[l - 1].isBlank()) {
                origIndent = leading(src[l - 1]);
            }
        }
        String fixIndent = null;
        for (String line : neu) {
            if (!line.isBlank()) {
                fixIndent = leading(line);
                break;
            }
        }
        if (origIndent == null || fixIndent == null || origIndent.length() <= fixIndent.length()
                || !origIndent.startsWith(fixIndent)) {
            return neu;
        }
        String pad = origIndent.substring(fixIndent.length());
        String[] out = new String[neu.length];
        for (int i = 0; i < neu.length; i++) {
            out[i] = neu[i].isBlank() ? neu[i] : pad + neu[i];
        }
        return out;
    }

    private static String leading(String line) {
        int i = 0;
        while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
            i++;
        }
        return line.substring(0, i);
    }

    private static boolean same(String a, String b) {
        return a.stripTrailing().equals(b.stripTrailing());
    }

    /** 줄 번호가 앞뒤가 맞고 파일 안에 있는지 */
    public boolean fitsIn(int fileLineCount) {
        if (code == null || startLine < 1) {
            return false;
        }
        if (isInsertion()) {
            return startLine <= fileLineCount + 1;
        }
        return endLine >= startLine && endLine <= fileLineCount;
    }
}

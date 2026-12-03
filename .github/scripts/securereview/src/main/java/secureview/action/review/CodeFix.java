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

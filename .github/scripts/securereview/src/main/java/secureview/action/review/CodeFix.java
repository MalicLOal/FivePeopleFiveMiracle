package secureview.action.review;

/**
 * 바로 반영할 수 있는 고친 코드. head 파일의 startLine~endLine 줄을 code로 바꾼다.
 *
 * <p>인라인 댓글의 GitHub suggestion 블록(Commit suggestion 버튼)과 diff 미리보기에 쓰인다.
 *
 * @param startLine 바꿀 첫 줄 (head 기준 새 파일 줄 번호)
 * @param endLine   바꿀 마지막 줄 (포함)
 * @param code      그 줄들을 대신할 코드. 들여쓰기까지 그대로 넣는다. 여러 줄이면 \n으로 구분
 */
public record CodeFix(int startLine, int endLine, String code) {

    /** 줄 번호가 앞뒤가 맞고 파일 안에 있는지 */
    public boolean fitsIn(int fileLineCount) {
        return startLine >= 1 && endLine >= startLine && endLine <= fileLineCount && code != null;
    }
}

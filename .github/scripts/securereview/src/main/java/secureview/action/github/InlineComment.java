package secureview.action.github;

/**
 * PR 인라인 리뷰 댓글 하나. 줄 번호는 head 기준 새 파일 줄 번호 (side = RIGHT).
 *
 * <p>startLine &lt; line이면 여러 줄 댓글이다. GitHub는 그 범위를 강조하고 line 줄 아래에 댓글을 보여 준다.
 * 범위는 한 Hunk 안에 있어야 한다. suggestion 블록은 이 범위 전체를 바꾼다.
 */
public record InlineComment(String path, int startLine, int line, String body) {

    public InlineComment {
        if (startLine > line) {
            throw new IllegalArgumentException("startLine(" + startLine + ") > line(" + line + ")");
        }
    }

    public boolean multiLine() {
        return startLine < line;
    }

    public boolean covers(int l) {
        return l >= startLine && l <= line;
    }
}

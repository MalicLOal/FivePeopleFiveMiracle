package secureview.action.github;

/** PR 인라인 리뷰 댓글 하나. line은 head 기준 새 파일 줄 번호 (side = RIGHT). */
public record InlineComment(String path, int line, String body) {
}

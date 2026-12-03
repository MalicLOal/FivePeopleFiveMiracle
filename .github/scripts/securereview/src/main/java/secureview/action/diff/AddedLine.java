package secureview.action.diff;

/** Hunk에서 새로 추가된 줄 하나. line은 PR head 기준 새 파일의 줄 번호. */
public record AddedLine(int line, String code) {
}

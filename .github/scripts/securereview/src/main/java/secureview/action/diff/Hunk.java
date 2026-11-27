package secureview.action.diff;

import java.util.List;

/**
 * Unified Diff의 Hunk(변경 덩어리) 하나.
 *
 * @param id           sha256(filePath + "\n" + header + "\n" + patch). 재실행 때 같은 Hunk를 알아보는 데 쓴다
 * @param filePath     저장소 기준 상대 경로 (새 파일 기준)
 * @param header       "@@ -15,3 +16,12 @@ ..." 줄 전체
 * @param oldStart     변경 전 시작 줄
 * @param oldCount     변경 전 줄 수
 * @param newStart     변경 후 시작 줄
 * @param newCount     변경 후 줄 수
 * @param addedLines   추가된 줄과 새 줄 번호
 * @param removedCount 삭제된 줄 수
 * @param patch        Hunk 본문 (헤더 제외)
 */
public record Hunk(
        String id,
        String filePath,
        String header,
        int oldStart,
        int oldCount,
        int newStart,
        int newCount,
        List<AddedLine> addedLines,
        int removedCount,
        String patch) {

    public Hunk {
        addedLines = List.copyOf(addedLines);
    }

    /** 이 줄이 이 Hunk에서 추가된 줄인지. 인라인 댓글은 추가된 줄에만 단다. */
    public boolean isAddedLine(int line) {
        for (AddedLine a : addedLines) {
            if (a.line() == line) {
                return true;
            }
        }
        return false;
    }

    public boolean deletionOnly() {
        return addedLines.isEmpty();
    }

    /** 사람이 읽기 좋은 위치 표시. 예: UserDao.java:30-34 */
    public String location() {
        int end = newStart + Math.max(newCount, 1) - 1;
        return filePath + ":" + newStart + (end > newStart ? "-" + end : "");
    }
}

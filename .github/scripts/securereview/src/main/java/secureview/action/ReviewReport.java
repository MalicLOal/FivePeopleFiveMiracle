package secureview.action;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import secureview.action.diff.Hunk;
import secureview.action.diff.HunkFilter;
import secureview.action.review.ResultValidator.Placed;

/** 한 번 실행한 결과 전체. 요약 댓글과 종료 코드가 여기서 나온다. */
public final class ReviewReport {

    public record FailedHunk(Hunk hunk, String reason) {
    }

    public String reviewerName = "";
    public int totalHunks;
    public int reviewedHunks;
    public Duration elapsed = Duration.ZERO;

    public final List<Placed> inline = new ArrayList<>();
    public final List<Placed> unplaced = new ArrayList<>();
    public final List<Placed> falsePositive = new ArrayList<>();
    public final List<Placed> undecided = new ArrayList<>();
    public final List<FailedHunk> failed = new ArrayList<>();
    public final List<HunkFilter.Skipped> skipped = new ArrayList<>();

    /** 이번 실행에서 새로 단 인라인 댓글 수 */
    public int postedInline;
    /** 이미 같은 댓글이 있어서 건너뛴 수 */
    public int duplicateInline;
    /** 인라인 댓글 게시 자체가 실패한 이유 (권한 부족 등) */
    public String postingError;
    /** 실행 전체를 멈추게 한 오류 (Diff를 못 받음 등) */
    public String fatalError;

    /** Action 단계를 실패로 표시해야 하는지. Hunk 일부 검토 실패는 요약에만 남기고 실패로 치지 않는다. */
    public boolean stepFailed() {
        return fatalError != null || postingError != null;
    }
}

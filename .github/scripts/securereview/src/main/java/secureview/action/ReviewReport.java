package secureview.action;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    /** Hunk id → 검토할 때 읽은 head 파일 전체. 고친 코드(suggestion)를 만들 때 쓴다 */
    public final Map<String, String> sourceByHunk = new HashMap<>();

    /** 이번 실행에서 새로 댓글에 넣은 취약점 수 */
    public int postedInline;
    /** 이번 실행에서 새로 단 Hunk 댓글 수 (Hunk 하나에 댓글 하나) */
    public int postedComments;
    /** 이미 같은 댓글이 있어서 건너뛴 수 */
    public int duplicateInline;
    /** 인라인 댓글 게시 자체가 실패한 이유 (권한 부족 등) */
    public String postingError;
    /** 실행 전체를 멈추게 한 오류 (Diff를 못 받음 등) */
    public String fatalError;

    /** 포크에서 온 PR이라 댓글 권한이 없을 수 있음. 이때 권한 오류는 단계 실패로 치지 않는다 */
    public boolean fromFork;
    /** 댓글 게시가 권한 부족으로 막혔는지 */
    public boolean postingDenied;

    /** 정적 분석: 사용한 도구 이름 (비어 있으면 정적 분석 없이 실행) */
    public List<String> staticTools = new ArrayList<>();
    /** 정적 분석 경고 전체 수 (이번 PR의 바뀐 줄 밖 경고 포함) */
    public int staticFindingCount;
    /** 정적 분석 경고가 하나도 걸리지 않아 LLM을 부르지 않은 Hunk 수 */
    public int noWarningHunks;
    /** 정적 분석 결과를 쓰지 못한 이유. 있으면 요약 맨 위에 경고로 보인다 */
    public String staticProblem;
    /** 외부 LLM API 사용 한도에 걸린 적이 있는지 */
    public boolean rateLimited;
    /** 시간 예산을 다 써서 검토하지 못한 Hunk가 있는지 */
    public boolean budgetExhausted;

    /** 수정안 검증(채무진 님 SuggestionValidator + Semgrep 재검사)을 했는지, 결과 id별 검사 결과 */
    public boolean fixCheckEnabled;
    public final Map<String, secureview.action.validation.FixChecker.Check> fixChecks = new HashMap<>();
    public int fixesPassed;
    public int fixesHidden;

    /** 지난 리뷰 대비 반영률. 비교할 지난 리뷰가 없으면 null */
    public secureview.action.validation.AdoptionTracker.Outcome adoption;
    /** 요약 댓글 끝에 숨겨 둘 반영률 기록 (다음 커밋에서 읽는다) */
    public String adoptionMarkers = "";

    /** Action 단계를 실패로 표시해야 하는지. Hunk 일부 검토 실패는 요약에만 남기고 실패로 치지 않는다. */
    public boolean stepFailed() {
        if (fatalError != null) {
            return true;
        }
        // 포크 PR은 원래 쓰기 권한이 없다. 실패로 표시하면 기여자가 자기 코드 문제로 오해하므로 성공으로 두고 로그·Step Summary로 알린다
        return postingError != null && !(fromFork && postingDenied);
    }
}

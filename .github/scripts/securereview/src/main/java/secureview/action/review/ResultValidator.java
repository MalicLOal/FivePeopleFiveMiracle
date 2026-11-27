package secureview.action.review;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import secureview.action.diff.Hunk;

/**
 * 검토기 결과를 믿기 전에 검사하고, 어디에 보여줄지 나눈다.
 * 인라인 댓글은 "TRUE_POSITIVE이고, 이 Hunk에서 추가된 줄을 가리키는" 결과에만 단다 (설계 문서 7절).
 */
public final class ResultValidator {

    public enum Bucket {
        /** 해당 줄에 인라인 댓글 */
        INLINE,
        /** 진짜 취약점이지만 댓글을 달 줄을 찾지 못함 → 요약에만 */
        UNPLACED,
        /** 오탐 추정 → 요약에만 */
        FALSE_POSITIVE,
        /** 판정 불가 → 요약에만 */
        UNDECIDED
    }

    public record Placed(Hunk hunk, ReviewFinding finding) {
    }

    public Map<Bucket, List<Placed>> classify(Hunk hunk, HunkReviewResponse response) {
        Map<Bucket, List<Placed>> out = new EnumMap<>(Bucket.class);
        for (Bucket b : Bucket.values()) {
            out.put(b, new ArrayList<>());
        }
        if (response == null) {
            return out;
        }
        for (ReviewFinding f : response.findings()) {
            if (f == null) {
                continue;
            }
            // 정해진 세 값이 아니면 버리고 판정 불가로 (기존 llm-server 규칙과 같음)
            ReviewFinding finding = Verdicts.ALL.contains(f.verdict()) ? f : f.withVerdict(Verdicts.UNDECIDED);
            Bucket bucket = switch (finding.verdict()) {
                case Verdicts.TRUE_POSITIVE -> hunk.isAddedLine(finding.line()) ? Bucket.INLINE : Bucket.UNPLACED;
                case Verdicts.LIKELY_FALSE_POSITIVE -> Bucket.FALSE_POSITIVE;
                default -> Bucket.UNDECIDED;
            };
            out.get(bucket).add(new Placed(hunk, finding));
        }
        return out;
    }
}

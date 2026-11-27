package secureview.action.review;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import secureview.action.diff.AddedLine;
import secureview.action.diff.Hunk;
import secureview.action.review.ResultValidator.Bucket;
import secureview.action.review.ResultValidator.Placed;

class ResultValidatorTest {

    private final Hunk hunk = new Hunk("h", "A.java", "@@ -10,2 +10,3 @@", 10, 2, 10, 3,
            List.of(new AddedLine(11, "bad();")), 0, " a\n+bad();\n b");

    private static ReviewFinding finding(int line, String verdict) {
        return new ReviewFinding("f" + line + verdict, "CWE-89", "HIGH", line, line, "t", verdict, 0.9, "e", List.of(line), "s", null);
    }

    @Test
    void 판정과_줄_위치에_따라_나눈다() {
        HunkReviewResponse res = new HunkReviewResponse("h", List.of(
                finding(11, Verdicts.TRUE_POSITIVE),          // 추가된 줄 → 인라인
                finding(12, Verdicts.TRUE_POSITIVE),          // Hunk 안이지만 문맥 줄 → 위치 확인 필요
                finding(99, Verdicts.TRUE_POSITIVE),          // Hunk 밖 → 위치 확인 필요
                finding(11, Verdicts.LIKELY_FALSE_POSITIVE),
                finding(11, Verdicts.UNDECIDED),
                finding(11, "MAYBE")));                       // 정해지지 않은 값 → 판정 불가

        Map<Bucket, List<Placed>> out = new ResultValidator().classify(hunk, res);

        assertEquals(1, out.get(Bucket.INLINE).size());
        assertEquals(2, out.get(Bucket.UNPLACED).size());
        assertEquals(1, out.get(Bucket.FALSE_POSITIVE).size());
        assertEquals(2, out.get(Bucket.UNDECIDED).size());
        assertEquals(Verdicts.UNDECIDED, out.get(Bucket.UNDECIDED).get(1).finding().verdict());
    }

    @Test
    void 응답이_비어도_문제없다() {
        Map<Bucket, List<Placed>> out = new ResultValidator().classify(hunk, new HunkReviewResponse("h", null));
        out.values().forEach(list -> assertEquals(0, list.size()));
    }
}

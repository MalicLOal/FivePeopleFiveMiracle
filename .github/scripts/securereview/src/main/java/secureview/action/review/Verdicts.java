package secureview.action.review;

import java.util.Set;

/** 판정 값. 기존 llm-server 형식 B와 같은 세 가지만 쓴다. */
public final class Verdicts {

    public static final String TRUE_POSITIVE = "TRUE_POSITIVE";
    public static final String LIKELY_FALSE_POSITIVE = "LIKELY_FALSE_POSITIVE";
    public static final String UNDECIDED = "UNDECIDED";

    public static final Set<String> ALL = Set.of(TRUE_POSITIVE, LIKELY_FALSE_POSITIVE, UNDECIDED);

    private Verdicts() {
    }
}

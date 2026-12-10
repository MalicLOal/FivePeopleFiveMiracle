package secureview.llm;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/** LlmOnlyBench 결과 jsonl을 표로 만든다. 테스트 단위로 센다 (기존 ApiBench와 같은 기준). */
final class CompareSummary {

    private CompareSummary() {
    }

    static String summary(List<JsonNode> records, int planned) {
        String model = records.isEmpty() ? "-" : records.get(0).path("model").asText();
        StringBuilder b = new StringBuilder("## LLM 단독 vs SecuReview (OWASP Benchmark, " + model + ")\n\n")
                .append("잰 테스트 ").append(records.size()).append(" / ").append(planned).append("건. ")
                .append("잡음 = 그 분류의 취약점을 보고함. 진짜 탐지율이 높고 오탐률이 낮을수록 좋다.\n\n")
                .append("| 분류 | 방식 | 진짜 탐지율 | 오탐률 (안전인데 잡음) | 정확도 | 테스트당 평균 초 | 테스트당 평균 토큰 |\n")
                .append("|---|---|---|---|---|---|---|\n");
        List<String> rows = new ArrayList<>(ApiBench.CATEGORIES.keySet());
        rows.add("전체");
        for (String category : rows) {
            List<JsonNode> rs = records.stream()
                    .filter(r -> category.equals("전체") || category.equals(r.path("category").asText())).toList();
            for (String method : List.of("llm", "tool")) {
                long reals = rs.stream().filter(r -> r.path("real").asBoolean()).count();
                long safes = rs.size() - reals;
                long tp = rs.stream().filter(r -> r.path("real").asBoolean() && r.path(method).path("flagged").asBoolean()).count();
                long fp = rs.stream().filter(r -> !r.path("real").asBoolean() && r.path(method).path("flagged").asBoolean()).count();
                double sec = rs.stream().mapToDouble(r -> r.path(method).path("sec").asDouble()).average().orElse(0);
                double tokens = rs.stream().mapToDouble(r -> r.path(method).path("tokens").asDouble()).average().orElse(0);
                b.append("| ").append(category)
                        .append(" | ").append(method.equals("llm") ? "LLM 단독" : "SecuReview")
                        .append(" | ").append(ratio(tp, reals))
                        .append(" | ").append(ratio(fp, safes))
                        .append(" | ").append(ratio(tp + (safes - fp), rs.size()))
                        .append(" | ").append(String.format("%.1f", sec))
                        .append(" | ").append(String.format("%.0f", tokens)).append(" |\n");
            }
        }
        // 신뢰도: 정적 분석이 경고한 진짜를 우리 판정(상수·LLM)이 지운 수. 0이어야 한다.
        long warnedReal = records.stream().filter(r -> r.path("real").asBoolean() && r.path("tool").path("warnings").asInt() > 0).count();
        long erased = records.stream().filter(r -> r.path("real").asBoolean() && r.path("tool").path("warnings").asInt() > 0
                && !r.path("tool").path("flagged").asBoolean()).count();
        long undecided = records.stream().mapToLong(r -> r.path("tool").path("undecided").asLong()).sum();
        long llmErrors = records.stream().filter(r -> r.path("llm").has("error")).count();
        long llmOther = records.stream().mapToLong(r -> r.path("llm").path("otherFindings").asLong()).sum();
        b.append("\n- SecuReview: Semgrep이 경고한 진짜 ").append(warnedReal).append("건 중 판정 단계가 지운 것 ")
                .append(erased).append("건, 판정 못 해 남긴 경고 ").append(undecided).append("건\n")
                .append("- LLM 단독: 응답 실패 ").append(llmErrors).append("건, 다른 분류의 보고 ").append(llmOther).append("건\n");
        return b.toString();
    }

    private static String ratio(long a, long b) {
        return b == 0 ? "-" : String.format("%d/%d (%.1f%%)", a, b, 100.0 * a / b);
    }
}

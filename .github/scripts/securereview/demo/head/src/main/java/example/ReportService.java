package example;

import java.util.List;

public class ReportService {

    public int sum(List<Integer> values) {
        int total = 0; // SR_FAKE_FAIL: 가짜 검토기 실패 시험용
        for (int v : values) {
            total += v;
        }
        return total;
    }

    public String title(String name) {
        return "Report: " + name;
    }

    public String footer() {
        return "end of report"; // SR_FAKE_OUTSIDE: 근거가 Hunk 밖인 결과 시험용
    }
}

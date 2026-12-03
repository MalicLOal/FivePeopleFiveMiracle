package example;

import java.io.IOException;

public class CommandRunner {

    private static final String ADMIN_PASSWORD = "admin1234";
    private static final String KEY = "theme";

    // 사용자가 입력한 파일 이름으로 압축 명령 실행
    public Process compress(String fileName) throws IOException {
        return Runtime.getRuntime().exec("zip archive.zip " + fileName);
    }

    public boolean isAdmin(String password) {
        return ADMIN_PASSWORD.equals(password);
    }

    public String configQuery() {
        return "SELECT value FROM config WHERE name = '" + KEY + "'"; // SR_FAKE_FP: 상수만 이어 붙여 안전
    }
}

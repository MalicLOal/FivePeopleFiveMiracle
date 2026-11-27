package secureview.action.github;

/** GitHub API 호출 실패. status는 HTTP 상태 코드 (통신 실패면 0). */
public class GitHubException extends Exception {

    private final int status;

    public GitHubException(int status, String message) {
        super(message);
        this.status = status;
    }

    public GitHubException(String message, Throwable cause) {
        super(message, cause);
        this.status = 0;
    }

    public int status() {
        return status;
    }

    /** 쓰기 권한이 없음. 포크에서 온 PR은 GITHUB_TOKEN이 읽기 전용이라 이렇게 된다. */
    public boolean permissionDenied() {
        return status == 401 || status == 403;
    }
}

package secureview.action.review;

/** 검토기가 이 Hunk를 검토하지 못했을 때. 메시지는 요약 댓글에 그대로 보인다. */
public class ReviewException extends Exception {

    public ReviewException(String message) {
        super(message);
    }

    public ReviewException(String message, Throwable cause) {
        super(message, cause);
    }
}

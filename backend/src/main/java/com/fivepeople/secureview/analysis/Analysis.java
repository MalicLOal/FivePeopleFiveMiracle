package com.fivepeople.secureview.analysis;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * analyses 테이블 = 분석 작업 1건 (API 명세 "DB 테이블 > analyses").
 * id가 곧 API의 jobId다.
 */
@Entity
@Table(name = "analyses")
public class Analysis {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** 작업 주인. 조회할 때마다 이 값과 로그인한 사용자를 비교한다 (IDOR 방지) */
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /** 사용자가 올린 원래 파일명 (화면 표시용) */
    @Column(name = "file_name", nullable = false)
    private String fileName;

    /** 서버 안의 저장 경로. 외부 API로 절대 내보내지 않는다 */
    @Column(name = "stored_path")
    private String storedPath;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private JobStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 3)
    private Stage stage;

    @Column(nullable = false)
    private int progress;

    @Column(length = 500)
    private String message;

    @Column(name = "elapsed_sec")
    private Double elapsedSec;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected Analysis() {}

    public Analysis(UUID userId, String fileName) {
        this.userId = userId;
        this.fileName = fileName;
        this.status = JobStatus.QUEUED;
        this.stage = Stage.S0;
        this.progress = 0;
        this.createdAt = Instant.now();
    }

    // ---- 상태 바꾸기 (파이프라인이 사용) ----

    public void moveTo(Stage stage, int progress) {
        this.status = JobStatus.RUNNING;
        this.stage = stage;
        this.progress = progress;
    }

    public void complete() {
        this.status = JobStatus.DONE;
        this.stage = Stage.S8;
        this.progress = 100;
        this.finishedAt = Instant.now();
        this.elapsedSec = secondsSince(createdAt, finishedAt);
    }

    public void fail(String userMessage) {
        this.status = JobStatus.FAILED;
        this.message = userMessage;
        this.finishedAt = Instant.now();
        this.elapsedSec = secondsSince(createdAt, finishedAt);
    }

    public void setStoredPath(String storedPath) { this.storedPath = storedPath; }

    /** 끝났으면 저장된 시간, 진행 중이면 지금까지 걸린 시간 */
    public double currentElapsedSec() {
        return elapsedSec != null ? elapsedSec : secondsSince(createdAt, Instant.now());
    }

    public boolean isFinished() {
        return status == JobStatus.DONE || status == JobStatus.FAILED;
    }

    private static double secondsSince(Instant from, Instant to) {
        return Math.round(Duration.between(from, to).toMillis() / 100.0) / 10.0; // 소수점 1자리
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getFileName() { return fileName; }
    public String getStoredPath() { return storedPath; }
    public JobStatus getStatus() { return status; }
    public Stage getStage() { return stage; }
    public int getProgress() { return progress; }
    public String getMessage() { return message; }
    public Instant getCreatedAt() { return createdAt; }
}

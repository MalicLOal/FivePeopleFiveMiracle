package com.fivepeople.secureview.analysis;

import com.fivepeople.secureview.analysis.dto.AnalysisDtos.JobCreatedResponse;
import com.fivepeople.secureview.analysis.pipeline.AnalysisPipeline;
import com.fivepeople.secureview.common.ApiException;
import com.fivepeople.secureview.common.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.UUID;

import static com.fivepeople.secureview.analysis.dto.AnalysisDtos.kst;

/**
 * ① 업로드 처리.
 *
 * [성훈 님] 업로드 API와 작업 큐는 성훈 님 담당이라, 이건 화면 개발과 데모 흐름을
 * 끝까지 돌려보기 위한 임시 구현이에요. 그대로 써도 되고 고쳐도 됩니다.
 * 저장 위치는 application.yml의 secureview.upload-dir 로 바꿀 수 있어요.
 */
@Service
public class AnalysisUploadService {

    private static final long MAX_BYTES = 1024 * 1024; // 1MB (명세 미정 사항: 성훈 님 확인)

    private final AnalysisRepository analysisRepository;
    private final AnalysisPipeline pipeline;
    private final Path uploadDir;

    public AnalysisUploadService(AnalysisRepository analysisRepository, AnalysisPipeline pipeline,
                                 @Value("${secureview.upload-dir:./uploads}") String uploadDir) {
        this.analysisRepository = analysisRepository;
        this.pipeline = pipeline;
        this.uploadDir = Path.of(uploadDir).toAbsolutePath().normalize();
    }

    public JobCreatedResponse upload(MultipartFile file, UUID userId) {
        validate(file);
        if (analysisRepository.existsByUserIdAndStatusIn(userId, EnumSet.of(JobStatus.QUEUED, JobStatus.RUNNING))) {
            throw new ApiException(ErrorCode.JOB_ALREADY_RUNNING);
        }

        // 1) DB에 작업 생성 (이때 UUID가 정해진다)
        Analysis analysis = analysisRepository.save(new Analysis(userId, cleanFileName(file.getOriginalFilename())));

        // 2) 디스크에는 원래 이름이 아니라 "{jobId}.java" 로 저장 (경로 조작 공격 방지)
        Path target = uploadDir.resolve(analysis.getId() + ".java");
        try {
            Files.createDirectories(uploadDir);
            file.transferTo(target);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        analysis.setStoredPath(target.toString());
        analysisRepository.save(analysis);

        // 3) 작업 큐에 넣기. 분석은 뒤에서 진행되고 응답은 바로 돌아간다 (202)
        pipeline.start(analysis.getId());

        return new JobCreatedResponse(analysis.getId(), analysis.getStatus(), kst(analysis.getCreatedAt()));
    }

    private static void validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_INPUT, "파일을 선택해 주세요.");
        }
        String name = file.getOriginalFilename();
        if (name == null || !name.toLowerCase().endsWith(".java")) {
            throw new ApiException(ErrorCode.INVALID_FILE_TYPE);
        }
        if (file.getSize() > MAX_BYTES) {
            throw new ApiException(ErrorCode.FILE_TOO_LARGE);
        }
    }

    /** 화면 표시용 이름에서 경로 부분을 떼고 길이를 제한 */
    private static String cleanFileName(String original) {
        String name = original == null ? "upload.java" : original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        return name.length() > 200 ? name.substring(name.length() - 200) : name;
    }
}

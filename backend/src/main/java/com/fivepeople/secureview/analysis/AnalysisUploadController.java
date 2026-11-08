package com.fivepeople.secureview.analysis;

import com.fivepeople.secureview.analysis.dto.AnalysisDtos.JobCreatedResponse;
import com.fivepeople.secureview.user.LoginUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** ① POST /api/analyses (multipart, 필드 이름 file) → 202 */
@RestController
public class AnalysisUploadController {

    private final AnalysisUploadService uploadService;

    public AnalysisUploadController(AnalysisUploadService uploadService) {
        this.uploadService = uploadService;
    }

    @PostMapping(value = "/api/analyses", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<JobCreatedResponse> upload(@RequestParam("file") MultipartFile file,
                                                     @AuthenticationPrincipal LoginUser me) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(uploadService.upload(file, me.getId()));
    }
}

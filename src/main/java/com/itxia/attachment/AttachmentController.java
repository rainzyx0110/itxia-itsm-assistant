package com.itxia.attachment;

import com.itxia.common.Result;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/attachments")
class AttachmentController {
    private final ScreenshotAttachments attachments;

    AttachmentController(ScreenshotAttachments attachments) {
        this.attachments = attachments;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    Result<ScreenshotAttachments.Upload> upload(@RequestParam MultipartFile file,
                                                @AuthenticationPrincipal Jwt jwt) throws IOException {
        return Result.ok(attachments.upload(Long.parseLong(jwt.getSubject()), file));
    }
}

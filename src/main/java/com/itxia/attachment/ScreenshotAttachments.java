package com.itxia.attachment;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ScreenshotAttachments {
    private static final Logger LOG = LoggerFactory.getLogger(ScreenshotAttachments.class);
    private static final long MAX_PIXELS = 10_000_000;
    private static final Pattern ERROR_CODE = Pattern.compile(
            "(?i)\\b0x\\h*[0-9a-f]{4,8}\\b|\\bERR_[A-Z][A-Z0-9_]{3,63}\\b"
                    + "|\\b(?:IRQL_NOT_LESS_OR_EQUAL|PAGE_FAULT_IN_NONPAGED_AREA|KERNEL_SECURITY_CHECK_FAILURE|INACCESSIBLE_BOOT_DEVICE|CRITICAL_PROCESS_DIED|SYSTEM_SERVICE_EXCEPTION)\\b");

    private final JdbcClient jdbc;
    private final Path storage;
    private final ObjectProvider<ImageUnderstandingService> ocr;

    ScreenshotAttachments(JdbcClient jdbc, @Value("${itxia.attachments.directory}") Path storage,
                          ObjectProvider<ImageUnderstandingService> ocr) {
        this.jdbc = jdbc;
        this.storage = storage.toAbsolutePath().normalize();
        this.ocr = ocr;
    }

    Upload upload(long user, MultipartFile file) throws IOException {
        BufferedImage image = decode(file);
        Files.createDirectories(storage);
        Path path = Files.createTempFile(storage, "shot-", ".png");
        try {
            if (!ImageIO.write(image, "PNG", path.toFile())) {
                throw new IOException("PNG writer unavailable");
            }
            OcrResult result = recognize(path);
            var key = new GeneratedKeyHolder();
            jdbc.sql("""
                    INSERT INTO sys_attachment (biz_type, uploader_id, file_name, content_type, file_size,
                                                storage_path, ocr_text, ocr_status)
                    VALUES ('CHAT_OCR', :user, :name, 'image/png', :size, :path, :text, :status)
                    """).param("user", user).param("name", displayName(file.getOriginalFilename()))
                    .param("size", Files.size(path)).param("path", path.getFileName().toString())
                    .param("text", result.text()).param("status", result.status())
                    .update(key, "id");
            return new Upload(key.getKey().longValue(), result.status(), result.text(), codes(result.text()));
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    public AttachmentInfo info(long user, long attachmentId) {
        var row = jdbc.sql("""
                SELECT id, file_name, ocr_text, ocr_status FROM sys_attachment
                WHERE id = :id AND uploader_id = :user AND biz_type = 'CHAT_OCR' AND deleted = FALSE
                """).param("id", attachmentId).param("user", user).query(InfoRow.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "截图不存在"));
        String text = row.ocrText() == null ? "" : row.ocrText();
        return new AttachmentInfo(row.id(), codes(text));
    }

    public List<AttachmentInfo> infos(long user, List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return ids.stream().filter(java.util.Objects::nonNull).distinct().limit(5)
                .map(id -> info(user, id)).toList();
    }

    public List<String> errorCodes(long user, long attachmentId) {
        String text = jdbc.sql("""
                SELECT COALESCE(ocr_text, '') FROM sys_attachment
                WHERE id = :id AND uploader_id = :user AND biz_type = 'CHAT_OCR' AND deleted = FALSE
                """).param("id", attachmentId).param("user", user).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "截图不存在"));
        return codes(text);
    }

    private OcrResult recognize(Path path) {
        ImageUnderstandingService engine = ocr.getIfAvailable();
        if (engine == null) {
            return new OcrResult("UNAVAILABLE", "");
        }
        try {
            String text = engine.recognize(path).strip();
            text = text.substring(0, text.offsetByCodePoints(0, Math.min(4000, text.codePointCount(0, text.length()))));
            return new OcrResult(text.isEmpty() ? "NO_TEXT" : "RECOGNIZED", text);
        } catch (RuntimeException failure) {
            LOG.warn("截图 OCR 暂不可用，异常类型={}", failure.getClass().getSimpleName());
            return new OcrResult("UNAVAILABLE", "");
        }
    }

    private static BufferedImage decode(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > 5 * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请上传 5 MB 以内的 PNG 或 JPEG 截图");
        }
        try (var input = file.getInputStream(); var stream = ImageIO.createImageInputStream(input)) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw invalidImage();
            }
            var reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!List.of("png", "jpeg").contains(format)) {
                    throw invalidImage();
                }
                reader.setInput(stream, true, true);
                if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "截图不得超过 1000 万像素");
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException invalid) {
            throw invalidImage();
        }
    }

    private static ResponseStatusException invalidImage() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法读取截图，请上传有效的 PNG 或 JPEG 文件");
    }

    public static List<String> codes(String text) {
        return ERROR_CODE.matcher(text).results()
                .map(match -> match.group().replaceAll("\\h+", "").toUpperCase(Locale.ROOT))
                .map(code -> code.startsWith("0X") ? "0x" + code.substring(2) : code)
                .distinct().limit(5).toList();
    }

    private static String displayName(String original) {
        if (original == null || original.isBlank()) {
            return "screenshot.png";
        }
        String name = original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "");
        return name.substring(0, name.offsetByCodePoints(0, Math.min(255, name.codePointCount(0, name.length()))));
    }

    record OcrResult(String status, String text) {}
    public record Upload(long attachmentId, String status, String text, List<String> errorCodes) {}
    public record AttachmentInfo(long attachmentId, List<String> errorCodes) {}
    record InfoRow(long id, String fileName, String ocrText, String ocrStatus) {}
}

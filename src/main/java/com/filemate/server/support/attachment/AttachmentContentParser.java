package com.filemate.server.support.attachment;

import com.filemate.server.support.document.OfficeDocumentParser;
import lombok.RequiredArgsConstructor;
import org.apache.tika.Tika;
import org.apache.tika.metadata.HttpHeaders;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;

/**
 * 统一执行附件 MIME 探测、POI 精细解析和 Tika 降级解析。
 *
 * <p>该组件不访问数据库，因此既能在线程池中执行，也便于使用可控替身测试
 * 超时和失败路径。</p>
 */
@Component
@RequiredArgsConstructor
public class AttachmentContentParser {

    public static final int MAX_EXTRACTED_CHARS = 200_000;

    private static final Logger log = LoggerFactory.getLogger(AttachmentContentParser.class);
    private static final Tika TIKA = new Tika();

    private final OfficeDocumentParser officeDocumentParser;

    public AttachmentParseResult parse(byte[] content,
                                       String originalName,
                                       String declaredMimeType) {
        Metadata metadata = new Metadata();
        metadata.set(TikaCoreProperties.RESOURCE_NAME_KEY, sanitizeFileName(originalName));
        if (declaredMimeType != null && !declaredMimeType.isBlank()) {
            metadata.set(HttpHeaders.CONTENT_TYPE, declaredMimeType);
        }

        String detectedMimeType = detectMimeType(content, originalName, declaredMimeType);
        metadata.set(HttpHeaders.CONTENT_TYPE, detectedMimeType);
        try {
            var officeResult = officeDocumentParser.parse(
                    content, detectedMimeType, MAX_EXTRACTED_CHARS);
            if (officeResult.isPresent()) {
                String text = normalizeExtractedText(officeResult.get().text());
                if (text.isBlank()) {
                    return noTextResult(detectedMimeType);
                }
                if (officeResult.get().truncated()) {
                    return truncatedResult(detectedMimeType, text);
                }
                return new AttachmentParseResult(
                        detectedMimeType, "READY", text, null, null);
            }
        } catch (Exception ex) {
            // 精细解析失败不直接拒绝附件，交给 Tika 兼容特殊或轻微损坏的 Office 文件。
            log.warn("POI parse failed, falling back to Tika: name={}, type={}",
                    sanitizeFileName(originalName), detectedMimeType);
        }

        BodyContentHandler handler = new BodyContentHandler(MAX_EXTRACTED_CHARS);
        try (ByteArrayInputStream input = new ByteArrayInputStream(content)) {
            new AutoDetectParser().parse(input, handler, metadata, new ParseContext());
            String text = normalizeExtractedText(handler.toString());
            if (text.isBlank()) {
                return noTextResult(detectedType(metadata, detectedMimeType));
            }
            return new AttachmentParseResult(
                    detectedType(metadata, detectedMimeType),
                    "READY",
                    text,
                    null,
                    null
            );
        } catch (Exception ex) {
            String partial = normalizeExtractedText(handler.toString());
            if (!partial.isBlank()) {
                return truncatedResult(detectedType(metadata, detectedMimeType), partial);
            }
            log.warn("Attachment parse failed: name={}, type={}",
                    sanitizeFileName(originalName), declaredMimeType);
            return new AttachmentParseResult(
                    detectedType(metadata, detectedMimeType),
                    "FAILED",
                    "",
                    "PARSE_FAILED",
                    "文件正文解析失败"
            );
        }
    }

    private String detectMimeType(byte[] content, String originalName, String fallback) {
        try {
            String detected = TIKA.detect(content, sanitizeFileName(originalName));
            return detected == null || detected.isBlank() ? fallback : detected;
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private AttachmentParseResult noTextResult(String detectedMimeType) {
        return new AttachmentParseResult(
                detectedMimeType,
                "UNSUPPORTED",
                "",
                "NO_TEXT_CONTENT",
                "文件中没有可供 Agent 解析的文本"
        );
    }

    private AttachmentParseResult truncatedResult(String detectedMimeType, String text) {
        return new AttachmentParseResult(
                detectedMimeType,
                "TRUNCATED",
                text,
                "CONTENT_TRUNCATED",
                "正文超过解析上限，已保留前 " + MAX_EXTRACTED_CHARS + " 个字符"
        );
    }

    private String detectedType(Metadata metadata, String fallback) {
        String detected = metadata.get(HttpHeaders.CONTENT_TYPE);
        return detected == null || detected.isBlank() ? fallback : detected;
    }

    private String normalizeExtractedText(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\u0000", "")
                .replaceAll("[\\t ]+\\n", "\n")
                .replaceAll("\\n{4,}", "\n\n\n")
                .trim();
    }

    private static String sanitizeFileName(String fileName) {
        if (fileName == null) {
            return "unknown";
        }
        return fileName.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }

    public record AttachmentParseResult(
            String detectedMimeType,
            String status,
            String text,
            String errorCode,
            String errorMessage
    ) {
    }
}

package com.filemate.server.support.attachment;

import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import org.apache.tika.Tika;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 在附件写入磁盘和进入异步解析队列前完成轻量边界校验。
 *
 * <p>真实类型以 Tika 检测结果为准。Android 常把未知文件声明为
 * application/octet-stream，因此不直接信任或强制匹配请求头 MIME。</p>
 */
@Component
public class AttachmentUploadValidator {

    public static final int MAX_FILE_NAME_CHARS = 255;

    private static final Tika TIKA = new Tika();
    private static final Pattern INVALID_FILE_NAME = Pattern.compile(
            "[\\\\/:*?\"<>|\\p{Cntrl}]");
    private static final Set<String> GENERIC_OFFICE_MIME_TYPES = Set.of(
            "application/x-tika-msoffice",
            "application/x-tika-ooxml"
    );
    private static final Map<String, FileFamily> EXTENSION_FAMILIES = Map.ofEntries(
            Map.entry("pdf", FileFamily.PDF),
            Map.entry("doc", FileFamily.WORD),
            Map.entry("docx", FileFamily.WORD),
            Map.entry("odt", FileFamily.WORD),
            Map.entry("rtf", FileFamily.WORD),
            Map.entry("xls", FileFamily.SPREADSHEET),
            Map.entry("xlsx", FileFamily.SPREADSHEET),
            Map.entry("ods", FileFamily.SPREADSHEET),
            Map.entry("csv", FileFamily.SPREADSHEET),
            Map.entry("ppt", FileFamily.PRESENTATION),
            Map.entry("pptx", FileFamily.PRESENTATION),
            Map.entry("odp", FileFamily.PRESENTATION),
            Map.entry("txt", FileFamily.TEXT),
            Map.entry("md", FileFamily.TEXT),
            Map.entry("markdown", FileFamily.TEXT),
            Map.entry("log", FileFamily.TEXT),
            Map.entry("json", FileFamily.TEXT),
            Map.entry("xml", FileFamily.TEXT),
            Map.entry("yaml", FileFamily.TEXT),
            Map.entry("yml", FileFamily.TEXT)
    );

    public ValidatedAttachment validate(
            String originalName,
            String declaredMimeType,
            byte[] content,
            long maxBytes
    ) {
        String fileName = validateFileName(originalName);
        if (content == null || content.length == 0) {
            throw new BusinessException(ApiErrorCode.ATTACHMENT_EMPTY);
        }
        if (content.length > maxBytes) {
            throw new BusinessException(ApiErrorCode.ATTACHMENT_TOO_LARGE);
        }

        String extension = extensionOf(fileName);
        FileFamily extensionFamily = extension == null
                ? null : EXTENSION_FAMILIES.get(extension);
        if (extension != null && extensionFamily == null) {
            throw new BusinessException(
                    ApiErrorCode.ATTACHMENT_TYPE_UNSUPPORTED,
                    "当前不支持解析 ." + extension + " 文件"
            );
        }

        String detectedMimeType = detectMimeType(content, fileName, declaredMimeType);
        FileFamily detectedFamily = familyOfMime(detectedMimeType);
        if (detectedFamily == null && extensionFamily != null
                && extensionFamily.isOffice()
                && GENERIC_OFFICE_MIME_TYPES.contains(detectedMimeType)) {
            // Tika 的通用 Office 容器仍可结合已允许的 Office 后缀确定文档家族。
            detectedFamily = extensionFamily;
        }
        if (detectedFamily == null) {
            if (extensionFamily != null) {
                throw new BusinessException(
                        ApiErrorCode.ATTACHMENT_TYPE_MISMATCH,
                        "文件内容与 ." + extension + " 扩展名不一致"
                );
            }
            throw new BusinessException(ApiErrorCode.ATTACHMENT_TYPE_UNSUPPORTED);
        }
        if (extensionFamily != null && !familiesCompatible(extensionFamily, detectedFamily)) {
            throw new BusinessException(
                    ApiErrorCode.ATTACHMENT_TYPE_MISMATCH,
                    "文件内容与 ." + extension + " 扩展名不一致"
            );
        }

        return new ValidatedAttachment(fileName, extension, detectedMimeType);
    }

    private String validateFileName(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            throw new BusinessException(
                    ApiErrorCode.ATTACHMENT_INVALID_FILENAME,
                    "文件名不能为空"
            );
        }
        String fileName = originalName.trim();
        if (!fileName.equals(originalName)
                || fileName.length() > MAX_FILE_NAME_CHARS
                || ".".equals(fileName)
                || "..".equals(fileName)
                || fileName.endsWith(".")
                || (fileName.startsWith(".") && fileName.indexOf('.', 1) < 0)
                || INVALID_FILE_NAME.matcher(fileName).find()) {
            throw new BusinessException(ApiErrorCode.ATTACHMENT_INVALID_FILENAME);
        }
        return fileName;
    }

    private String detectMimeType(byte[] content, String fileName, String fallback) {
        try {
            String detected = TIKA.detect(content, fileName);
            if (detected != null && !detected.isBlank()) {
                return normalizeMimeType(detected);
            }
        } catch (Exception ignored) {
            // 继续使用请求头 MIME 做最后兜底；后续仍会经过支持类型白名单。
        }
        return normalizeMimeType(fallback);
    }

    private String normalizeMimeType(String mimeType) {
        if (mimeType == null || mimeType.isBlank()) {
            return "application/octet-stream";
        }
        int parameterStart = mimeType.indexOf(';');
        String baseType = parameterStart >= 0
                ? mimeType.substring(0, parameterStart) : mimeType;
        return baseType.trim().toLowerCase(Locale.ROOT);
    }

    private FileFamily familyOfMime(String mimeType) {
        if (mimeType.startsWith("txt/")
                || Set.of(
                "application/json",
                "application/xml",
                "application/rtf"
        ).contains(mimeType)) {
            return FileFamily.TEXT;
        }
        return switch (mimeType) {
            case "application/pdf" -> FileFamily.PDF;
            case "application/msword",
                 "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                 "application/vnd.oasis.opendocument.text" -> FileFamily.WORD;
            case "application/vnd.ms-excel",
                 "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                 "application/vnd.oasis.opendocument.spreadsheet" -> FileFamily.SPREADSHEET;
            case "application/vnd.ms-powerpoint",
                 "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                 "application/vnd.oasis.opendocument.presentation" -> FileFamily.PRESENTATION;
            default -> null;
        };
    }

    private boolean familiesCompatible(FileFamily extension, FileFamily detected) {
        // CSV 经常被 Tika 识别为 text/plain；RTF 也可能按 text/rtf 返回。
        return extension == detected
                || extension == FileFamily.SPREADSHEET && detected == FileFamily.TEXT
                || extension == FileFamily.WORD && detected == FileFamily.TEXT;
    }

    private String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0 || dot == fileName.length() - 1) {
            return null;
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private enum FileFamily {
        PDF,
        WORD,
        SPREADSHEET,
        PRESENTATION,
        TEXT;

        private boolean isOffice() {
            return this == WORD || this == SPREADSHEET || this == PRESENTATION;
        }
    }

    public record ValidatedAttachment(
            String fileName,
            String extension,
            String detectedMimeType
    ) {
    }
}

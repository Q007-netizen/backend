package com.filemate.server.integration;

import com.filemate.server.domain.dto.AuthResultDTO;
import com.filemate.server.domain.vo.AttachmentVO;
import com.filemate.server.enums.ApiErrorCode;
import com.filemate.server.exception.BusinessException;
import com.filemate.server.infrastructure.AttachmentStorage;
import com.filemate.server.support.attachment.AttachmentCleanupScheduler;
import com.filemate.server.support.attachment.AttachmentContentParser;
import com.filemate.server.support.attachment.AttachmentParsingPersistenceService;
import com.filemate.server.service.IAttachmentService;
import com.filemate.server.service.IAuthService;
import com.filemate.server.service.IJwtService;
import com.filemate.server.utils.RequestContext;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用独立 MySQL 数据库验证鉴权事务、Flyway 映射和 Token 生命周期。
 *
 * 运行前设置：
 * FILEMATE_RUN_MYSQL_TESTS=true
 * FILEMATE_TEST_DB_URL=jdbc:mysql://localhost:3306/filemate_auth_it...
 * FILEMATE_TEST_DB_USERNAME=root
 * FILEMATE_TEST_DB_PASSWORD=...
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "FILEMATE_RUN_MYSQL_TESTS", matches = "true")
class AuthFlowIntegrationTest {

    @Autowired
    private IAuthService authService;

    @Autowired
    private IAttachmentService attachmentService;

    @Autowired
    private AttachmentParsingPersistenceService attachmentParsingPersistenceService;

    @Autowired
    private AttachmentStorage attachmentStorage;

    @Autowired
    private AttachmentCleanupScheduler attachmentCleanupScheduler;

    @Autowired
    private IJwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Flyway flyway;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> requiredEnvironment("FILEMATE_TEST_DB_URL"));
        registry.add("spring.datasource.username",
                () -> requiredEnvironment("FILEMATE_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password",
                () -> requiredEnvironment("FILEMATE_TEST_DB_PASSWORD"));
        registry.add("filemate.guest-id-pepper", () -> "integration-guest-pepper");
        registry.add("filemate.auth-audit-pepper", () -> "integration-audit-pepper");
        registry.add("filemate.storage-root", () -> "./target/test-attachments");
        // 使用单条分页，真实验证清理任务会继续读取下一页。
        registry.add("filemate.attachment.cleanup-batch-size", () -> "1");
        registry.add("filemate.jwt.private-key-path", () -> "");
        registry.add("filemate.jwt.public-key-path", () -> "");
        registry.add("spring.autoconfigure.exclude", () -> String.join(",",
                "org.springframework.ai.model.deepseek.autoconfigure.DeepSeekChatAutoConfiguration",
                "org.springframework.ai.model.deepseek.autoconfigure.DeepSeekEmbeddingAutoConfiguration",
                "org.springframework.ai.model.deepseek.autoconfigure.DeepSeekImageAutoConfiguration"));
    }

    @BeforeEach
    void prepareRequestContext() {
        RequestContext.setRequestId(UUID.randomUUID().toString());
        RequestContext.setClientIp("127.0.0.1");
        RequestContext.setUserAgent("FileMate-Integration-Test");
    }

    @AfterEach
    void clearRequestContext() {
        RequestContext.clear();
    }

    @Test
    void flywayAutomaticallyMigratesTheEmptyDatabase() {
        // 不手工执行 SQL：上下文启动成功且当前版本为 1，
        // 证明 Flyway 已在鉴权服务使用数据库前完成 V1 自动迁移。
        assertNotNull(flyway.info().current());
        assertEquals("3", flyway.info().current().getVersion().getVersion());
        assertEquals(1, count(
                "SELECT COUNT(*) FROM information_schema.tables "
                        + "WHERE table_schema = DATABASE() AND table_name = 'fm_auth_audit'"));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND table_name = 'fm_attachment' "
                        + "AND column_name = 'file_cleaned_at'"));
        assertEquals(2, count(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND table_name = 'fm_message' "
                        + "AND column_name IN ('request_fingerprint', 'reply_to_message_id')"));
    }

    @Test
    void accountLoginPersistsJwtRefreshTokenAndAudit() {
        String username = insertUser("login");

        AuthResultDTO result = authService.login(
                username, "correct-password", "installation-login", "integration-device");

        assertNotNull(jwtService.verifyAndParse(result.getAccessToken()));
        assertEquals("ACCOUNT", result.getPrincipalType());
        assertEquals(1, count(
                "SELECT COUNT(*) FROM fm_refresh_token WHERE user_id = "
                        + "(SELECT id FROM fm_user WHERE username = ?)",
                username));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM fm_auth_audit WHERE event_type = 'LOGIN_SUCCESS' "
                        + "AND user_id = (SELECT id FROM fm_user WHERE username = ?)",
                username));
    }

    @Test
    void fiveFailedLoginsCommitAccountLockAndAuditRows() {
        String username = insertUser("lock");

        for (int attempt = 1; attempt <= 5; attempt++) {
            BusinessException error = assertThrows(BusinessException.class,
                    () -> authService.login(
                            username, "wrong-password", "installation-lock", "integration-device"));
            assertEquals(ApiErrorCode.LOGIN_FAILED, error.getErrorCode());
        }

        Integer failedCount = jdbcTemplate.queryForObject(
                "SELECT failed_login_count FROM fm_user WHERE username = ?",
                Integer.class,
                username
        );
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM fm_user WHERE username = ?",
                String.class,
                username
        );
        assertEquals(5, failedCount);
        assertEquals("LOCKED", status);
        assertEquals(5, count(
                "SELECT COUNT(*) FROM fm_auth_audit WHERE event_type = 'LOGIN_FAILED' "
                        + "AND user_id = (SELECT id FROM fm_user WHERE username = ?)",
                username));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM fm_auth_audit WHERE failure_code = 'ACCOUNT_LOCKED' "
                        + "AND user_id = (SELECT id FROM fm_user WHERE username = ?)",
                username));
    }

    @Test
    void refreshRotationInvalidatesOldTokenAndReplayRevokesFamily() {
        String username = insertUser("refresh");
        AuthResultDTO login = authService.login(
                username, "correct-password", "installation-refresh", "integration-device");

        AuthResultDTO rotated = authService.refresh(login.getRefreshToken());
        assertNotEquals(login.getRefreshToken(), rotated.getRefreshToken());

        BusinessException replay = assertThrows(BusinessException.class,
                () -> authService.refresh(login.getRefreshToken()));
        assertEquals(ApiErrorCode.REFRESH_TOKEN_REPLAY, replay.getErrorCode());

        assertEquals(0, count(
                "SELECT COUNT(*) FROM fm_refresh_token WHERE revoked_at IS NULL "
                        + "AND user_id = (SELECT id FROM fm_user WHERE username = ?)",
                username));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM fm_auth_audit WHERE event_type = 'REFRESH_REPLAY' "
                        + "AND user_id = (SELECT id FROM fm_user WHERE username = ?)",
                username));
    }

    @Test
    void guestSessionRefreshAndLogoutPersistLifecycle() {
        AuthResultDTO guest = authService.createGuestSession(
                "guest-installation-" + UUID.randomUUID(), "integration-device");
        AuthResultDTO rotated = authService.refresh(guest.getRefreshToken());

        authService.logout(rotated.getRefreshToken());

        assertEquals("GUEST", rotated.getPrincipalType());
        assertFalse(rotated.isServerAiKey());
        assertEquals(0, count(
                "SELECT COUNT(*) FROM fm_refresh_token WHERE revoked_at IS NULL AND guest_id IS NOT NULL"));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM fm_auth_audit WHERE event_type = 'LOGOUT' AND user_id IS NULL"));
    }

    @Test
    void attachmentTextIsPersistedAsOrderedChunks() throws Exception {
        String username = insertUser("attachment");
        Long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM fm_user WHERE username = ?", Long.class, username);
        String conversationId = UUID.randomUUID().toString();
        jdbcTemplate.update(
                "INSERT INTO fm_conversation "
                        + "(public_id, user_id, title, model, status) "
                        + "VALUES (?, ?, 'Attachment Test', 'deepseek-test', 'ACTIVE')",
                conversationId,
                userId
        );

        String content = ("段落标题\n" + "alpha beta 文件正文 ".repeat(70) + "\n\n").repeat(12);
        AttachmentVO attachment = attachmentService.upload(
                conversationId,
                UUID.randomUUID().toString(),
                "chunk-test.txt",
                "txt/plain",
                content.getBytes(StandardCharsets.UTF_8),
                userId,
                "ACCOUNT"
        );
        assertEquals("QUEUED", attachment.getParseStatus());
        attachment = awaitParsingFinished(attachment.getAttachmentId(), userId);

        Integer persistedChunks = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM fm_attachment_chunk c "
                        + "JOIN fm_attachment a ON a.id = c.attachment_id "
                        + "WHERE a.public_id = ?",
                Integer.class,
                attachment.getAttachmentId()
        );
        Integer minimumIndex = jdbcTemplate.queryForObject(
                "SELECT MIN(c.chunk_index) FROM fm_attachment_chunk c "
                        + "JOIN fm_attachment a ON a.id = c.attachment_id "
                        + "WHERE a.public_id = ?",
                Integer.class,
                attachment.getAttachmentId()
        );
        Integer maximumIndex = jdbcTemplate.queryForObject(
                "SELECT MAX(c.chunk_index) FROM fm_attachment_chunk c "
                        + "JOIN fm_attachment a ON a.id = c.attachment_id "
                        + "WHERE a.public_id = ?",
                Integer.class,
                attachment.getAttachmentId()
        );
        Integer invalidRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM fm_attachment_chunk c "
                        + "JOIN fm_attachment a ON a.id = c.attachment_id "
                        + "WHERE a.public_id = ? AND "
                        + "(c.content = '' OR c.char_end <= c.char_start "
                        + "OR c.estimated_tokens <= 0 OR CHAR_LENGTH(c.content_hash) <> 64)",
                Integer.class,
                attachment.getAttachmentId()
        );

        assertNotNull(persistedChunks);
        assertTrue(persistedChunks >= 3);
        assertEquals(persistedChunks.intValue(), attachment.getChunkCount());
        assertEquals(0, minimumIndex);
        assertEquals(persistedChunks - 1, maximumIndex);
        assertEquals(0, invalidRows);
        assertTrue(attachment.getSummaryPreview().length() <= 1000);

        Long attachmentDbId = jdbcTemplate.queryForObject(
                "SELECT id FROM fm_attachment WHERE public_id = ?",
                Long.class,
                attachment.getAttachmentId()
        );
        String storageKey = jdbcTemplate.queryForObject(
                "SELECT storage_key FROM fm_attachment WHERE public_id = ?",
                String.class,
                attachment.getAttachmentId()
        );
        Path physicalFile = Path.of(attachmentStorage.getRootPath()).resolve(storageKey);
        assertTrue(Files.exists(physicalFile));

        attachmentService.delete(attachment.getAttachmentId(), userId, "ACCOUNT");
        assertEquals("DELETED", attachmentStatus(attachmentDbId));
        assertNull(attachmentSummary(attachment.getAttachmentId()));
        assertEquals(0, chunkCount(attachmentDbId));
        awaitPhysicalFileDeleted(physicalFile);
        awaitFileCleaned(attachmentDbId);
    }

    @Test
    void officeAttachmentsPersistSheetAndSlideMarkers() throws Exception {
        String username = insertUser("office");
        Long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM fm_user WHERE username = ?", Long.class, username);
        String conversationId = UUID.randomUUID().toString();
        jdbcTemplate.update(
                "INSERT INTO fm_conversation "
                        + "(public_id, user_id, title, model, status) "
                        + "VALUES (?, ?, 'Office Test', 'deepseek-test', 'ACTIVE')",
                conversationId,
                userId
        );

        AttachmentVO workbook = attachmentService.upload(
                conversationId,
                UUID.randomUUID().toString(),
                "office-test.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                createXlsx(),
                userId,
                "ACCOUNT"
        );
        AttachmentVO presentation = attachmentService.upload(
                conversationId,
                UUID.randomUUID().toString(),
                "office-test.pptx",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                createPptx(),
                userId,
                "ACCOUNT"
        );
        assertEquals("QUEUED", workbook.getParseStatus());
        assertEquals("QUEUED", presentation.getParseStatus());
        workbook = awaitParsingFinished(workbook.getAttachmentId(), userId);
        presentation = awaitParsingFinished(presentation.getAttachmentId(), userId);

        String workbookText = attachmentSummary(workbook.getAttachmentId());
        String presentationText = attachmentSummary(presentation.getAttachmentId());
        assertEquals("READY", workbook.getParseStatus());
        assertTrue(workbookText.contains("[Sheet: 设备清单]"));
        assertTrue(workbookText.contains("Row 2: 文件服务器\t3"));
        assertEquals("READY", presentation.getParseStatus());
        assertTrue(presentationText.contains("[Slide: 1]"));
        assertTrue(presentationText.contains("FileMate 汇报"));
        assertTrue(presentationText.contains("[Slide: 2]"));
        assertTrue(presentationText.contains("附件精细解析完成"));

        // 使用正式删除链路回收测试文件，避免 target/test-attachments 积累样例。
        attachmentService.delete(workbook.getAttachmentId(), userId, "ACCOUNT");
        attachmentService.delete(presentation.getAttachmentId(), userId, "ACCOUNT");
    }

    @Test
    void timeoutAndDeletionRejectLateParsingResults() {
        String username = insertUser("late-result");
        Long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM fm_user WHERE username = ?", Long.class, username);
        String conversationId = UUID.randomUUID().toString();
        jdbcTemplate.update(
                "INSERT INTO fm_conversation "
                        + "(public_id, user_id, title, model, status) "
                        + "VALUES (?, ?, 'Late Result Test', 'deepseek-test', 'ACTIVE')",
                conversationId,
                userId
        );
        Long conversationDbId = jdbcTemplate.queryForObject(
                "SELECT id FROM fm_conversation WHERE public_id = ?",
                Long.class,
                conversationId
        );

        long timedOutId = insertParsingAttachment(conversationDbId, "timeout");
        attachmentParsingPersistenceService.markTimedOut(timedOutId);
        boolean timeoutSaved = attachmentParsingPersistenceService.complete(
                timedOutId,
                readyResult("超时后才返回的正文")
        );
        assertFalse(timeoutSaved);
        assertEquals("FAILED", attachmentStatus(timedOutId));
        assertEquals("PARSE_TIMEOUT", attachmentErrorCode(timedOutId));
        assertEquals(0, chunkCount(timedOutId));

        long deletedId = insertParsingAttachment(conversationDbId, "deleted");
        jdbcTemplate.update(
                "UPDATE fm_attachment SET parse_status = 'DELETED', deleted_at = NOW(3) "
                        + "WHERE id = ?",
                deletedId
        );
        boolean deletedSaved = attachmentParsingPersistenceService.complete(
                deletedId,
                readyResult("删除后才返回的正文")
        );
        assertFalse(deletedSaved);
        assertEquals("DELETED", attachmentStatus(deletedId));
        assertEquals(0, chunkCount(deletedId));
    }

    @Test
    void dailyCleanupUsesCursorPagesAndSkipsFutureAttachments() throws Exception {
        String username = insertUser("scheduled-cleanup");
        Long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM fm_user WHERE username = ?", Long.class, username);
        String conversationId = UUID.randomUUID().toString();
        jdbcTemplate.update(
                "INSERT INTO fm_conversation "
                        + "(public_id, user_id, title, model, status) "
                        + "VALUES (?, ?, 'Cleanup Test', 'deepseek-test', 'ACTIVE')",
                conversationId,
                userId
        );
        Long conversationDbId = jdbcTemplate.queryForObject(
                "SELECT id FROM fm_conversation WHERE public_id = ?",
                Long.class,
                conversationId
        );

        Instant now = Instant.now();
        CleanupCandidate firstDue = insertCleanupCandidate(
                conversationDbId, "first-due", now.minusSeconds(60));
        CleanupCandidate secondDue = insertCleanupCandidate(
                conversationDbId, "second-due", now.minusSeconds(30));
        CleanupCandidate future = insertCleanupCandidate(
                conversationDbId, "future", now.plusSeconds(3_600));

        try {
            AttachmentCleanupScheduler.CleanupReport report =
                    attachmentCleanupScheduler.runCleanupCycle(now);

            assertEquals(2, report.scanned());
            assertEquals(2, report.cleaned());
            assertEquals(0, report.failed());
            assertFalse(report.skipped());
            assertTrue(Files.notExists(firstDue.file()));
            assertTrue(Files.notExists(secondDue.file()));
            assertTrue(Files.exists(future.file()));
            assertTrue(isFileCleaned(firstDue.attachmentId()));
            assertTrue(isFileCleaned(secondDue.attachmentId()));
            assertFalse(isFileCleaned(future.attachmentId()));
            assertNull(attachmentSummary(firstDue.publicId()));
            assertEquals(0, chunkCount(firstDue.attachmentId()));
        } finally {
            attachmentStorage.delete(future.storageKey());
        }
    }

    private CleanupCandidate insertCleanupCandidate(Long conversationId,
                                                     String suffix,
                                                     Instant expiresAt) throws Exception {
        String publicId = UUID.randomUUID().toString();
        String storageKey = UUID.randomUUID() + ".txt";
        attachmentStorage.store(
                new ByteArrayInputStream(("cleanup-" + suffix).getBytes(StandardCharsets.UTF_8)),
                storageKey
        );
        jdbcTemplate.update(
                "INSERT INTO fm_attachment "
                        + "(public_id, conversation_id, client_attachment_id, original_name, "
                        + "storage_key, declared_mime_type, extension, size_bytes, sha256, "
                        + "parse_status, summary_text, extracted_char_count, chunk_count, "
                        + "expires_at, deleted_at) "
                        + "VALUES (?, ?, ?, ?, ?, 'text/plain', 'txt', 1, ?, "
                        + "'DELETED', '待清理正文', 5, 1, ?, ?)",
                publicId,
                conversationId,
                UUID.randomUUID().toString(),
                suffix + ".txt",
                storageKey,
                "0".repeat(64),
                expiresAt,
                Instant.now()
        );
        Long attachmentId = jdbcTemplate.queryForObject(
                "SELECT id FROM fm_attachment WHERE public_id = ?",
                Long.class,
                publicId
        );
        jdbcTemplate.update(
                "INSERT INTO fm_attachment_chunk "
                        + "(attachment_id, chunk_index, content, char_start, char_end, "
                        + "estimated_tokens, content_hash) "
                        + "VALUES (?, 0, '待清理正文', 0, 5, 5, ?)",
                attachmentId,
                "1".repeat(64)
        );
        return new CleanupCandidate(
                attachmentId,
                publicId,
                storageKey,
                Path.of(attachmentStorage.getRootPath()).resolve(storageKey)
        );
    }

    private boolean isFileCleaned(long attachmentId) {
        return count(
                "SELECT COUNT(*) FROM fm_attachment "
                        + "WHERE id = ? AND file_cleaned_at IS NOT NULL",
                attachmentId
        ) == 1;
    }

    private record CleanupCandidate(
            long attachmentId,
            String publicId,
            String storageKey,
            Path file
    ) {
    }

    private long insertParsingAttachment(Long conversationId, String suffix) {
        String publicId = UUID.randomUUID().toString();
        jdbcTemplate.update(
                "INSERT INTO fm_attachment "
                        + "(public_id, conversation_id, client_attachment_id, original_name, "
                        + "storage_key, declared_mime_type, extension, size_bytes, sha256, "
                        + "parse_status, extracted_char_count, chunk_count) "
                        + "VALUES (?, ?, ?, ?, ?, 'text/plain', 'txt', 1, ?, 'PARSING', 0, 0)",
                publicId,
                conversationId,
                UUID.randomUUID().toString(),
                suffix + ".txt",
                UUID.randomUUID() + ".txt",
                "0".repeat(64)
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM fm_attachment WHERE public_id = ?",
                Long.class,
                publicId
        );
    }

    private AttachmentContentParser.AttachmentParseResult readyResult(String text) {
        return new AttachmentContentParser.AttachmentParseResult(
                "txt/plain", "READY", text, null, null);
    }

    private String attachmentStatus(long attachmentId) {
        return jdbcTemplate.queryForObject(
                "SELECT parse_status FROM fm_attachment WHERE id = ?",
                String.class,
                attachmentId
        );
    }

    private String attachmentErrorCode(long attachmentId) {
        return jdbcTemplate.queryForObject(
                "SELECT parse_error_code FROM fm_attachment WHERE id = ?",
                String.class,
                attachmentId
        );
    }

    private int chunkCount(long attachmentId) {
        return count(
                "SELECT COUNT(*) FROM fm_attachment_chunk WHERE attachment_id = ?",
                attachmentId
        );
    }

    private String attachmentSummary(String publicId) {
        return jdbcTemplate.queryForObject(
                "SELECT summary_text FROM fm_attachment WHERE public_id = ?",
                String.class,
                publicId
        );
    }

    private AttachmentVO awaitParsingFinished(String attachmentId,
                                              Long userId) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            AttachmentVO attachment = attachmentService.get(
                    attachmentId, userId, "ACCOUNT");
            if (!"QUEUED".equals(attachment.getParseStatus())
                    && !"PARSING".equals(attachment.getParseStatus())) {
                return attachment;
            }
            Thread.sleep(50);
        }
        fail("附件解析未在 15 秒内完成: " + attachmentId);
        throw new IllegalStateException("unreachable");
    }

    private void awaitPhysicalFileDeleted(Path file) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (Files.notExists(file)) {
                return;
            }
            Thread.sleep(25);
        }
        fail("附件物理文件未在 5 秒内异步删除: " + file.getFileName());
    }

    /**
     * 物理文件删除与数据库状态更新存在极短时间差，轮询避免异步测试偶发失败。
     */
    private void awaitFileCleaned(long attachmentId) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (isFileCleaned(attachmentId)) {
                return;
            }
            Thread.sleep(25);
        }
        fail("附件清理状态未在 5 秒内写入: " + attachmentId);
    }

    private static byte[] createXlsx() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("设备清单");
            sheet.createRow(0).createCell(0).setCellValue("设备");
            sheet.getRow(0).createCell(1).setCellValue("数量");
            sheet.createRow(1).createCell(0).setCellValue("文件服务器");
            sheet.getRow(1).createCell(1).setCellValue(3);
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private static byte[] createPptx() throws Exception {
        try (XMLSlideShow slideShow = new XMLSlideShow();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            addPptxSlide(slideShow, "FileMate 汇报");
            addPptxSlide(slideShow, "附件精细解析完成");
            slideShow.write(output);
            return output.toByteArray();
        }
    }

    private static void addPptxSlide(XMLSlideShow slideShow, String text) {
        XSLFSlide slide = slideShow.createSlide();
        XSLFTextBox textBox = slide.createTextBox();
        textBox.setText(text);
    }

    private String insertUser(String suffix) {
        String username = "it_" + suffix + "_" + UUID.randomUUID().toString().substring(0, 8);
        jdbcTemplate.update(
                "INSERT INTO fm_user "
                        + "(username, password_hash, display_name, status, failed_login_count) "
                        + "VALUES (?, ?, ?, 'ACTIVE', 0)",
                username,
                passwordEncoder.encode("correct-password"),
                "Integration User"
        );
        return username;
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " must be set for MySQL integration tests");
        }
        return value;
    }
}

package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmMessageFileRef;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.mapper.FmMessageFileRefMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

// ════════════════════════════════════════════════════════════════════
// 【新增 2026-08-06】上一轮文件列表上下文
//
// 变更型智能体（RENAME/MOVE/DELETE/FAVORITE/CATEGORY）此前无法读取上一轮
// FIND / 待选择候选的文件列表，导致"把第三个文件重命名"这类序号引用失败。
// 本服务从 fm_message_file_ref 加载会话中最近一条 SEARCH_RESULT 的文件引用
// （按 itemIndex 保持与用户看到的一致顺序），供智能体注入上下文，
// 模型通过 targetItemIndex 引用其中的文件，服务端用可信 UID 二次解析。
// ════════════════════════════════════════════════════════════════════
@Service
@RequiredArgsConstructor
public class ConversationFileListContext {

    /** 注入上下文的文件数量上限，与候选文件上限保持一致。 */
    public static final int MAX_CONTEXT_FILES = 50;

    private final FmConversationMapper conversationMapper;
    private final FmMessageFileRefMapper messageFileRefMapper;

    /**
     * 加载会话中最近一次 SEARCH_RESULT 的文件引用列表，顺序与用户看到的一致。
     *
     * @param conversationPublicId 会话公开 ID
     * @param internalDeviceId     内部设备 ID（引用必须属于当前设备，避免串设备）
     * @return 按 itemIndex 升序的引用列表；无有效引用时返回空列表
     */
    public List<FileRefEntry> loadRecentSearchResult(
            String conversationPublicId,
            Long internalDeviceId
    ) {
        if (conversationPublicId == null || conversationPublicId.isBlank()
                || internalDeviceId == null) {
            return List.of();
        }
        FmConversation conversation = conversationMapper.selectOne(
                new LambdaQueryWrapper<FmConversation>()
                        .eq(FmConversation::getPublicId, conversationPublicId)
                        .isNull(FmConversation::getDeletedAt)
        );
        if (conversation == null) {
            return List.of();
        }
        Long latestMessageId = messageFileRefMapper.selectLatestSearchResultMessageId(
                conversation.getId(), internalDeviceId
        );
        if (latestMessageId == null) {
            return List.of();
        }
        List<FmMessageFileRef> refs =
                messageFileRefMapper.selectByMessageAndDevice(latestMessageId, internalDeviceId);

        List<FileRefEntry> entries = new ArrayList<>();
        for (FmMessageFileRef ref : refs) {
            // 文件 UID 是最终可信解析的唯一身份，缺失时跳过。
            if (ref.getFileUidSnapshot() == null || ref.getFileUidSnapshot().isBlank()) {
                continue;
            }
            entries.add(new FileRefEntry(
                    ref.getItemIndex() == null ? 0 : ref.getItemIndex(),
                    ref.getFileUidSnapshot(),
                    ref.getFileNameSnapshot(),
                    ref.getFileIndexId()
            ));
        }
        entries.sort(Comparator.comparingInt(FileRefEntry::itemIndex));
        if (entries.size() > MAX_CONTEXT_FILES) {
            return List.copyOf(entries.subList(0, MAX_CONTEXT_FILES));
        }
        return List.copyOf(entries);
    }

    /**
     * 一条文件引用。fileUid 为稳定身份，fileName 仅用于展示，fileIndexId 备用。
     */
    public record FileRefEntry(
            int itemIndex,
            String fileUid,
            String fileName,
            Long fileIndexId
    ) {
    }
}

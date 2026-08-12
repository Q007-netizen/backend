package com.filemate.server.support.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.filemate.server.domain.po.FmConversation;
import com.filemate.server.domain.po.FmMessageFileRef;
import com.filemate.server.mapper.FmConversationMapper;
import com.filemate.server.mapper.FmMessageFileRefMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// ════════════════════════════════════════════════════════════════════
// 【新增 2026-08-06】ConversationFileListContext 单元测试
// 覆盖：按 itemIndex 保序、空引用返回空、跳过无 UID 引用。
// ════════════════════════════════════════════════════════════════════
class ConversationFileListContextTest {

    private final FmConversationMapper conversationMapper = mock(FmConversationMapper.class);
    private final FmMessageFileRefMapper refMapper = mock(FmMessageFileRefMapper.class);

    private FmConversation conversation(Long id) {
        FmConversation conversation = new FmConversation();
        conversation.setId(id);
        conversation.setPublicId("c-" + id);
        return conversation;
    }

    private FmMessageFileRef ref(int itemIndex, String uid, String name) {
        FmMessageFileRef ref = new FmMessageFileRef();
        ref.setItemIndex(itemIndex);
        ref.setFileUidSnapshot(uid);
        ref.setFileNameSnapshot(name);
        ref.setFileIndexId((long) itemIndex);
        return ref;
    }

    @Test
    void returnsEntriesOrderedByItemIndex() {
        when(conversationMapper.selectOne(any())).thenReturn(conversation(100L));
        when(refMapper.selectLatestSearchResultMessageId(100L, 10L)).thenReturn(500L);
        // 故意乱序存放，验证按 itemIndex 升序返回（与用户看到顺序一致）
        when(refMapper.selectByMessageAndDevice(500L, 10L)).thenReturn(List.of(
                ref(2, "uid-3", "image-3.jpg"),
                ref(0, "uid-1", "image-1.jpg"),
                ref(1, "uid-2", "image-2.jpg")
        ));

        ConversationFileListContext context =
                new ConversationFileListContext(conversationMapper, refMapper);
        List<ConversationFileListContext.FileRefEntry> entries =
                context.loadRecentSearchResult("c-100", 10L);

        assertEquals(3, entries.size());
        assertEquals("uid-1", entries.get(0).fileUid());
        assertEquals("uid-2", entries.get(1).fileUid());
        assertEquals("uid-3", entries.get(2).fileUid());
        assertEquals(0, entries.get(0).itemIndex());
        assertEquals("image-1.jpg", entries.get(0).fileName());
    }

    @Test
    void returnsEmptyWhenConversationOrLatestMessageMissing() {
        when(conversationMapper.selectOne(any())).thenReturn(null);
        ConversationFileListContext context =
                new ConversationFileListContext(conversationMapper, refMapper);
        assertTrue(context.loadRecentSearchResult("c-100", 10L).isEmpty());

        when(conversationMapper.selectOne(any())).thenReturn(conversation(100L));
        when(refMapper.selectLatestSearchResultMessageId(100L, 10L)).thenReturn(null);
        assertTrue(context.loadRecentSearchResult("c-100", 10L).isEmpty());
    }

    @Test
    void skipsEntriesWithoutFileUid() {
        when(conversationMapper.selectOne(any())).thenReturn(conversation(100L));
        when(refMapper.selectLatestSearchResultMessageId(100L, 10L)).thenReturn(500L);
        when(refMapper.selectByMessageAndDevice(500L, 10L)).thenReturn(List.of(
                ref(0, "", "blank.jpg"),
                ref(1, "uid-2", "image-2.jpg")
        ));

        ConversationFileListContext context =
                new ConversationFileListContext(conversationMapper, refMapper);
        List<ConversationFileListContext.FileRefEntry> entries =
                context.loadRecentSearchResult("c-100", 10L);

        assertEquals(1, entries.size());
        assertEquals("uid-2", entries.get(0).fileUid());
    }
}

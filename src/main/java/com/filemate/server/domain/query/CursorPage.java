package com.filemate.server.domain.query;

import java.util.List;

/**
 * 游标分页响应。
 * 用于对话列表和消息列表的分页返回。
 *
 * @param <T> 列表项类型
 */
public class CursorPage<T> {

    private final List<T> items;
    private final String nextCursor;
    private final boolean hasMore;

    public CursorPage(List<T> items, String nextCursor, boolean hasMore) {
        this.items = items;
        this.nextCursor = nextCursor;
        this.hasMore = hasMore;
    }

    public List<T> getItems() { return items; }
    public String getNextCursor() { return nextCursor; }
    public boolean isHasMore() { return hasMore; }
}

package com.filemate.server.infrastructure;

import java.io.InputStream;

/**
 * 附件存储抽象接口。
 * 开发环境使用本地文件系统，后续可替换为 MinIO/S3。
 */
public interface AttachmentStorage {

    /**
     * 存储文件，返回 storage_key。
     */
    String store(InputStream inputStream, String storageKey) throws Exception;

    /**
     * 打开已保存文件。调用方负责关闭返回的流。
     */
    InputStream open(String storageKey) throws Exception;

    /**
     * 删除文件。
     */
    void delete(String storageKey) throws Exception;

    /**
     * 获取文件根目录路径（用于验证路径安全）。
     */
    String getRootPath();
}

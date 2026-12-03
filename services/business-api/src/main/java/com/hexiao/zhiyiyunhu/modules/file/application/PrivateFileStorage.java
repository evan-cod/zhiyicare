package com.hexiao.zhiyiyunhu.modules.file.application;

import java.io.InputStream;
import java.nio.file.Path;

/**
 * 私有存储端口。实现必须保证：
 * - 存储键只能由服务端生成，不接受客户端提供；
 * - 写入先落临时文件、校验摘要后原子移动；
 * - 读取路径被限制在根目录内，防止路径穿越。
 */
public interface PrivateFileStorage {

    record Stored(String key, String sha256, long size) {
    }

    Stored store(InputStream content, String suggestedExtension);

    InputStream open(String storedKey);

    void delete(String storedKey);

    Path root();
}

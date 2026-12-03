package com.hexiao.zhiyiyunhu.modules.file.api;

import java.io.InputStream;
import java.util.List;
import java.util.Optional;

/**
 * 文件模块对外能力。其他模块只通过文件 ID 引用文件，不接触存储键或磁盘路径。
 */
public interface FileAccessApi {

    record FileMeta(Long id, String originalName, String contentType, long sizeBytes, String sha256,
                    String status, Long ownerUserId) {
    }

    Optional<FileMeta> find(Long fileId);

    /** 绑定文件到业务对象；已绑定到其它对象时拒绝。 */
    void attach(String businessType, Long businessId, List<Long> fileIds);

    /** 校验文件存在、属于指定业务对象且已完成绑定。 */
    boolean isAttachedTo(Long fileId, String businessType, Long businessId);

    /** 校验一组文件都属于同一业务对象（用于报告输入完整性检查）。 */
    List<FileMeta> requireAttached(String businessType, Long businessId, List<Long> fileIds);

    /** 读取私有内容，仅供内部服务取源文件；调用方负责先做授权。 */
    InputStream openStream(Long fileId);
}

package com.hexiao.zhiyiyunhu.modules.file.api;

import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;

/** 各业务模块实现自己的附件读授权，文件模块不反向依赖业务 Mapper。 */
public interface FileBusinessAccessHandler {

    String businessType();

    void requireReadable(CurrentUserView actor, Long businessId);

    /** 需要按不可变文件版本收紧权限的模块可覆盖；旧业务保持原授权行为。 */
    default void requireReadable(CurrentUserView actor, Long businessId, Long fileId) {
        requireReadable(actor, businessId);
    }
}

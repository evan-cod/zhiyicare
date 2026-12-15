package com.hexiao.zhiyiyunhu.modules.caretask.api;

/** Read-only task lifecycle checks used when coordinating resident discharge. */
public interface CareTaskApi {
    long countOpenTasks(Long residentId);
}

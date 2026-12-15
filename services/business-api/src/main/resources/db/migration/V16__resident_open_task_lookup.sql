-- 入住退住检查未完成护理任务，按老人和状态快速定位。
ALTER TABLE care_task
    ADD KEY idx_task_resident_open (resident_id, status, id);

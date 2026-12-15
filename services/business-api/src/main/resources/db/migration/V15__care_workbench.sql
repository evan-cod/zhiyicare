-- 到期队列和当前分配联合过滤，不改写历史护理任务。
ALTER TABLE care_task
    ADD KEY idx_task_due (status, window_end, id),
    ADD KEY idx_task_owner_due (assignee_id, status, window_end, resident_id);

DELETE rp FROM sys_role_permission rp
JOIN sys_role r ON r.id = rp.role_id
JOIN sys_permission p ON p.id = rp.permission_id
WHERE r.code = 'SUPERVISOR' AND p.code = 'care-task:execute';

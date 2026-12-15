"""业务查询工具（白名单）。

每个工具都通过 Java 内部接口执行，Java 依据会话用户的数据范围过滤。
Python 不接收浏览器提交的"角色"或"老人 ID 集合"，也不生成 SQL。
"""

from __future__ import annotations

import logging

from zhiyi_ai.application.dependencies import Container

logger = logging.getLogger(__name__)

TOOL_DEFINITIONS = [
    {
        "name": "dashboard_overview",
        "description": "查询当前用户可见范围的统计概览：在住老人数、床位占用、今日任务完成情况。",
        "parameters": {"type": "object", "properties": {}, "required": []},
    },
    {
        "name": "resident_summary",
        "description": "按姓名查询老人概况（仅返回授权范围内的老人，敏感字段脱敏）。",
        "parameters": {
            "type": "object",
            "properties": {"name": {"type": "string", "description": "老人姓名，可部分匹配"}},
            "required": ["name"],
        },
    },
    {
        "name": "care_tasks_today",
        "description": "查询今日护理任务的完成情况，可按状态筛选。",
        "parameters": {
            "type": "object",
            "properties": {"status": {"type": "string", "enum": ["PENDING", "IN_PROGRESS", "COMPLETED", "CANCELLED"]}},
            "required": [],
        },
    },
]

ALLOWED_TOOLS = {d["name"] for d in TOOL_DEFINITIONS}


async def run_tool(container: Container, name: str, arguments: dict, user_context: dict) -> dict:
    if not isinstance(name, str) or name not in ALLOWED_TOOLS:
        return {"error": "不允许的工具"}
    if not isinstance(arguments, dict):
        return {"error": "工具参数格式不正确"}

    if name == "dashboard_overview":
        data = await container.java.post("/internal/v1/ai/tools/dashboard", user_context)
        return data

    if name == "resident_summary":
        keyword = str(arguments.get("name", "")).strip()
        if not keyword or len(keyword) > 32:
            return {"error": "请提供 1–32 个字符的姓名"}
        data = await container.java.post("/internal/v1/ai/tools/resident",
                                         {**user_context, "name": keyword})
        return data

    if name == "care_tasks_today":
        status = arguments.get("status") or None
        allowed_statuses = {"PENDING", "IN_PROGRESS", "COMPLETED", "CANCELLED"}
        if status is not None and status not in allowed_statuses:
            return {"error": "不支持的任务状态"}
        data = await container.java.post("/internal/v1/ai/tools/care-tasks",
                                         {**user_context, "status": status})
        return data

    return {"error": "工具未实现"}

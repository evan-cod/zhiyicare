# shared/constants

| 文件 | 职责 |
| --- | --- |
| `status.ts` | 浏览器侧状态文案与 tone 语义；`statusOf(table, key)` 对未知枚举原样返回、对空值返回 `—` |

新增后端枚举时在这里补状态表。展示层使用 `UiStatus` 或对应语义类，不依赖 Element Plus；状态元数据仅保留实际消费的 `label` 与 `tone`。

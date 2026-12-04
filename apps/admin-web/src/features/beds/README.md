# 床位可视化

床位业务接口、权限分支和非视觉状态机集中在本模块；新版展示页位于 `src/ui/pages/beds/`。

| 文件 | 职责 |
| --- | --- |
| `api/beds.ts` | 封装楼栋、楼层、房间、床位结构，床位启停及入住、转床、退住接口；沿用同源 `/api/v1` 与统一 HTTP 客户端 |
| `composables/useBedLayout.ts` | 统一布局/纯结构取数、床位统计、受限信息保护、楼栋选择、弹窗状态、请求竞态与全部变更操作 |
| `src/ui/pages/beds/BedLayoutPage.vue` | 当前唯一床位展示页；旧 feature 页面已删除 |

权限保持服务端定义：`facility:read` 查看授权入住布局，`facility:manage` 配置纯设施结构，`admission:manage` 办理入住、转床和退住。只有结构权限时不会请求 `/bed-layout`。

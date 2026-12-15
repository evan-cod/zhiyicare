# 前端基础：app

| 文件 | 职责 |
| --- | --- |
| `main.ts` | 创建 Vue 应用，安装 Pinia 与路由，加载本地 Figtree、`ui/styles/foundation.css` 与 `ui/styles/interactions.css` |
| `App.vue` | 顶层路由容器与唯一全局 toast host |

应用不再注册 Element Plus；`index.html` 是唯一 HTML 入口。

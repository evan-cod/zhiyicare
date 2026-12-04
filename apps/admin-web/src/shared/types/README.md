# shared/types

跨 feature 的最小公共类型与格式化工具（`formatTime` 等），只放多个 feature 都会用到、且不依赖业务 API 定义的内容。

feature 私有的请求/响应类型保留在各自 `api/` 目录，不进入这里，避免 shared 反向依赖业务模块。

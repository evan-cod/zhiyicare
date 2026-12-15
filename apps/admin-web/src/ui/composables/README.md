# 展示状态

`toast.ts` 提供 success/error/info/warning 消息、自动消失计时与主动关闭。业务请求生命周期仍由 `features/**/composables` 负责。

- `interaction.ts` 负责共享选中背景定位、点击反馈、滚动比例和翻页回到列表开头。选中背景按实际控件位置与尺寸计算，浏览器不支持尺寸观察时保留原来的选中样式。
- `useWorkspaceScroll.ts` 观察主视口和当前路由内容，更新顶栏进度与返回顶部按钮。切页与卸载断开监听，护理助手由消息区自行管理滚动。

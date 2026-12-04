/// <reference types="vite/client" />
declare module '*.vue' {
  import type { DefineComponent } from 'vue'
  // SFC 默认导出没有稳定对外契约，这里只描述「是个组件」，不用 {} 作为 props/state 占位
  const component: DefineComponent<object, object, any>
  export default component
}

import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'
import ts from 'typescript'
import { createPinia, setActivePinia } from 'pinia'
import { isNavigationFailure, NavigationFailureType } from 'vue-router'

// 使用实际路由、守卫和账号 store；只替换浏览器 history、页面组件与 HTTP。
function asModule(source) {
  const js = ts.transpileModule(source, {
    compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 }
  }).outputText
  return 'data:text/javascript;base64,' + Buffer.from(js).toString('base64')
}
const storeSource = (await readFile(new URL('../../src/stores/auth.ts', import.meta.url), 'utf8'))
  .replace("from 'pinia'", `from '${import.meta.resolve('pinia')}'`)
  .replace("import { http } from '@/shared/api/http'", 'const http = { get: async () => { throw new Error("anonymous") } }')
const storeUrl = asModule(storeSource)
const { useAuthStore } = await import(storeUrl)
const routerSource = (await readFile(new URL('../../src/router/index.ts', import.meta.url), 'utf8'))
  .replaceAll('createWebHistory', 'createMemoryHistory')
  .replace("from 'vue-router'", `from '${import.meta.resolve('vue-router')}'`)
  .replace("from '@/stores/auth'", `from '${storeUrl}'`)
  .replace(/\(\) => import\('[^']+\.vue'\)/g, '() => Promise.resolve({ render: () => null })')

test('三角色首页、管理员回退与异常权限不循环', { timeout: 5000 }, async () => {
  setActivePinia(createPinia())
  const auth = useAuthStore()
  const { default: router } = await import(asModule(routerSource))
  const setUser = (role, permissions) => {
    auth.me = { id: 1, username: role, displayName: role, roles: [role], permissions }
  }
  await router.push('/system')
  assert.equal(router.currentRoute.value.path, '/login')
  setUser('ADMIN', ['system:manage'])
  await router.push('/dashboard')
  assert.equal(router.currentRoute.value.path, '/system')
  await router.push('/login')
  await router.push('/system')
  assert.equal(router.currentRoute.value.path, '/system')
  setUser('SUPERVISOR', ['dashboard:read'])
  await router.push('/login')
  await router.push('/system')
  assert.equal(router.currentRoute.value.path, '/dashboard')
  setUser('CAREGIVER', ['care-task:read'])
  await router.push('/system')
  assert.equal(router.currentRoute.value.path, '/my-tasks')
  setUser('ADMIN', [])
  for (const path of ['/system', '/dashboard', '/beds']) {
    const failure = await router.push(path)
    assert.ok(isNavigationFailure(failure, NavigationFailureType.aborted))
    assert.equal(router.currentRoute.value.path, '/my-tasks')
  }
  const reportRoute = router.getRoutes().find((route) => route.name === 'report-detail')
  assert.equal(reportRoute.props.default({ params: { id: '608' } }).reportId, 608)
})

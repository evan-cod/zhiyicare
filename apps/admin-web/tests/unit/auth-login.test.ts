import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, type App } from 'vue'
import { createPinia } from 'pinia'
import { useAuthStore, type Me } from '@/stores/auth'
import { demoAccounts, useLogin } from '@/features/auth/composables/useLogin'
import LoginPage from '@/ui/pages/auth/LoginPage.vue'

const mocks = vi.hoisted(() => ({
  push: vi.fn(),
  toastError: vi.fn(),
  query: { redirect: undefined as unknown },
  navigationFailure: { reason: 'test-navigation-failure' }
}))

vi.mock('vue-router', () => ({
  useRoute: () => ({ query: mocks.query }),
  useRouter: () => ({ push: mocks.push }),
  isNavigationFailure: (failure: unknown) => failure === mocks.navigationFailure
}))

vi.mock('@/ui/composables/toast', () => ({
  toast: { error: mocks.toastError }
}))

type LoginState = ReturnType<typeof useLogin>
const mounted: Array<{ app: App; root: HTMLElement }> = []

function makeMe(role: string): Me {
  return {
    id: 1,
    username: 'login-test',
    displayName: '登录测试',
    roles: [role],
    permissions: []
  }
}

function setupAuth(role = 'SUPERVISOR') {
  const pinia = createPinia()
  const auth = useAuthStore(pinia)
  const login = vi.spyOn(auth, 'login').mockImplementation(async () => {
    auth.me = makeMe(role)
    return auth.me
  })
  return { pinia, auth, login }
}

function mountComposable(role = 'SUPERVISOR') {
  const session = setupAuth(role)
  let state!: LoginState
  const Host = defineComponent({
    setup() {
      state = useLogin()
      return () => h('div')
    }
  })
  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(Host)
  app.use(session.pinia)
  app.mount(root)
  mounted.push({ app, root })
  return { ...session, state }
}

function mountPage(role = 'SUPERVISOR') {
  const session = setupAuth(role)
  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(LoginPage)
  app.use(session.pinia)
  app.mount(root)
  mounted.push({ app, root })
  return { ...session, root }
}

async function flush() {
  for (let index = 0; index < 8; index += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function fillForm(state: LoginState, username = 'supervisor', password = 'Super@123456') {
  state.form.username = username
  state.form.password = password
}

function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => {
    resolve = done
  })
  return { promise, resolve }
}

beforeEach(() => {
  vi.resetAllMocks()
  mocks.query.redirect = undefined
  mocks.push.mockResolvedValue(undefined)
})

afterEach(() => {
  while (mounted.length) {
    const { app, root } = mounted.pop()!
    app.unmount()
    root.remove()
  }
  vi.restoreAllMocks()
  vi.unstubAllEnvs()
})

describe('useLogin', () => {
  it('保留全部演示凭据，并按原行为填入账号和密码', () => {
    const { state } = mountComposable()

    expect(demoAccounts).toEqual([
      { label: '护理主管', username: 'supervisor', password: 'Super@123456', scope: '全机构业务' },
      { label: '护理员', username: 'caregiver', password: 'Care@123456', scope: '本人任务' },
      { label: '管理员', username: 'admin', password: 'Admin@123456', scope: '系统配置' }
    ])
    expect(state.showDemo).toBe(true)

    state.fill(demoAccounts[1])
    expect(state.form).toEqual({ username: 'caregiver', password: 'Care@123456' })
  })

  it('仅在 VITE_DEMO_ACCOUNTS 精确为 false 时隐藏演示账号', () => {
    vi.stubEnv('VITE_DEMO_ACCOUNTS', 'false')
    const hidden = mountComposable()
    expect(hidden.state.showDemo).toBe(false)

    vi.stubEnv('VITE_DEMO_ACCOUNTS', 'true')
    const visible = mountComposable()
    expect(visible.state.showDemo).toBe(true)
  })

  it('账号或密码为空时不发起认证，也不弹全局错误', async () => {
    const { state, login } = mountComposable()

    await state.submit()
    expect(state.errorText.value).toBe('请输入账号和密码')
    expect(login).not.toHaveBeenCalled()

    state.form.username = 'supervisor'
    await state.submit()
    expect(state.errorText.value).toBe('请输入账号和密码')
    expect(login).not.toHaveBeenCalled()
    expect(mocks.toastError).not.toHaveBeenCalled()
    expect(state.loading.value).toBe(false)
  })

  it('只 trim 登录账号，保留密码和字符串 redirect 的原始内容', async () => {
    const { state, login } = mountComposable()
    fillForm(state, '  supervisor  ', '  password with spaces  ')
    mocks.query.redirect = '/reports?status=PENDING'

    await state.submit()

    expect(login).toHaveBeenCalledWith('supervisor', '  password with spaces  ')
    expect(mocks.push).toHaveBeenCalledWith('/reports?status=PENDING')
    expect(state.errorText.value).toBe('')
    expect(state.loading.value).toBe(false)
  })

  it('历史入口回跳统一交给 SPA 路由守卫处理', async () => {
    const { state } = mountComposable('SUPERVISOR')
    fillForm(state)
    mocks.query.redirect = '/legacy-workspace'

    await state.submit()
    expect(mocks.push).toHaveBeenCalledWith('/legacy-workspace')
  })

  it.each([
    ['SUPERVISOR', '/dashboard'],
    ['CAREGIVER', '/my-tasks'],
    ['ADMIN', '/system']
  ])('redirect 不是字符串时按 %s 的角色首页回退', async (role, homePath) => {
    const { state } = mountComposable(role)
    fillForm(state)
    mocks.query.redirect = ['/dashboard', '/system']

    await state.submit()

    expect(mocks.push).toHaveBeenCalledWith(homePath)
  })

  it('把导航失败转换为原有权限提示并显示全局错误', async () => {
    const { state } = mountComposable()
    fillForm(state)
    mocks.query.redirect = '/forbidden'
    mocks.push.mockResolvedValue(mocks.navigationFailure)

    await state.submit()

    const message = '当前账号无法进入该页面，请联系管理员检查首页权限'
    expect(state.errorText.value).toBe(message)
    expect(mocks.toastError).toHaveBeenCalledWith(message)
    expect(state.loading.value).toBe(false)
  })

  it('保留服务端错误消息，并为非 Error 失败提供原回退文案', async () => {
    const { state, login } = mountComposable()
    fillForm(state)
    login.mockRejectedValueOnce(new Error('账号或密码错误'))

    await state.submit()
    expect(state.errorText.value).toBe('账号或密码错误')
    expect(mocks.toastError).toHaveBeenCalledWith('账号或密码错误')

    login.mockRejectedValueOnce({})
    await state.submit()
    expect(state.errorText.value).toBe('登录失败')
    expect(mocks.toastError).toHaveBeenCalledWith('登录失败')
    expect(state.loading.value).toBe(false)
  })

  it('认证期间保持 loading，完成后无论成功失败都复位', async () => {
    const { state, login } = mountComposable()
    fillForm(state)
    const pending = deferred<Me>()
    login.mockReturnValueOnce(pending.promise)

    const request = state.submit()
    expect(state.loading.value).toBe(true)
    pending.resolve(makeMe('SUPERVISOR'))
    await request
    expect(state.loading.value).toBe(false)

    login.mockRejectedValueOnce(new Error('失败'))
    await state.submit()
    expect(state.loading.value).toBe(false)
  })
})

describe('新登录页行为', () => {
  it('切换演示角色同步选中状态和职责预览，且不会自动登录', async () => {
    const { root, login } = mountPage()
    const roleCards = Array.from(root.querySelectorAll<HTMLButtonElement>('.role-card'))
    const preview = root.querySelector<HTMLElement>('.workspace-preview')!
    expect(roleCards.every((card) => card.getAttribute('aria-pressed') === 'false')).toBe(true)
    expect(preview.textContent).toContain('选择一个演示角色')

    for (const [index, feature] of ['报告审核', '本人任务', '床位结构'].entries()) {
      roleCards[index].click()
      await nextTick()

      expect(roleCards.map((card) => card.getAttribute('aria-pressed'))).toEqual(
        roleCards.map((_, cardIndex) => String(cardIndex === index))
      )
      expect(root.querySelector<HTMLInputElement>('#login-username')!.value).toBe(demoAccounts[index].username)
      expect(root.querySelector<HTMLInputElement>('#login-password')!.value).toBe(demoAccounts[index].password)
      expect(preview.textContent).toContain(feature)
    }

    expect(preview.textContent).not.toContain('报告审核')
    expect(preview.textContent).not.toContain('老人档案')
    expect(login).not.toHaveBeenCalled()
    expect(mocks.push).not.toHaveBeenCalled()
  })

  it.each([
    ['账号', '#login-username', 'another-account'],
    ['密码', '#login-password', 'another-password']
  ])('手动修改%s后清除演示选中状态和对应职责预览', async (_, selector, value) => {
    const { root } = mountPage()
    const supervisor = root.querySelector<HTMLButtonElement>('button[aria-label="填入护理主管演示账号"]')!
    supervisor.click()
    await nextTick()
    expect(supervisor.getAttribute('aria-pressed')).toBe('true')

    const input = root.querySelector<HTMLInputElement>(selector)!
    input.value = value
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await nextTick()

    expect(root.querySelector('.role-card[aria-pressed="true"]')).toBeNull()
    expect(root.querySelector('.workspace-preview')?.textContent).toContain('选择一个演示角色')
    expect(root.querySelector('.workspace-preview')?.textContent).not.toContain('报告审核')
    expect(input.value).toBe(value)
  })

  it('密码显示切换保留原值且不提交，切换演示角色后重新隐藏密码', async () => {
    const { root, login } = mountPage()
    root.querySelector<HTMLButtonElement>('button[aria-label="填入护理主管演示账号"]')!.click()
    await nextTick()
    const password = root.querySelector<HTMLInputElement>('#login-password')!
    const toggle = root.querySelector<HTMLButtonElement>('.password-toggle')!

    expect(password.type).toBe('password')
    expect(toggle.type).toBe('button')
    toggle.click()
    await nextTick()
    expect(password.type).toBe('text')
    expect(password.value).toBe('Super@123456')
    expect(toggle.getAttribute('aria-label')).toBe('隐藏密码')
    expect(toggle.getAttribute('aria-pressed')).toBe('true')

    toggle.click()
    await nextTick()
    expect(password.type).toBe('password')
    expect(password.value).toBe('Super@123456')
    expect(toggle.getAttribute('aria-label')).toBe('显示密码')
    expect(toggle.getAttribute('aria-pressed')).toBe('false')

    toggle.click()
    await nextTick()
    root.querySelector<HTMLButtonElement>('button[aria-label="填入护理员演示账号"]')!.click()
    await nextTick()
    expect(password.type).toBe('password')
    expect(password.value).toBe('Care@123456')
    expect(toggle.getAttribute('aria-pressed')).toBe('false')
    expect(login).not.toHaveBeenCalled()
  })

  it('演示角色按钮填充原生表单并沿用相同认证与跳转流程', async () => {
    const { root, login } = mountPage()
    mocks.query.redirect = '/my-tasks'

    root.querySelector<HTMLButtonElement>('button[aria-label="填入护理员演示账号"]')!.click()
    await nextTick()
    expect(root.querySelector<HTMLInputElement>('#login-username')!.value).toBe('caregiver')
    expect(root.querySelector<HTMLInputElement>('#login-password')!.value).toBe('Care@123456')

    root.querySelector('form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flush()

    expect(login).toHaveBeenCalledWith('caregiver', 'Care@123456')
    expect(mocks.push).toHaveBeenCalledWith('/my-tasks')
  })

  it('空表单显示可访问错误且不请求登录', async () => {
    const { root, login } = mountPage()

    root.querySelector('form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flush()

    expect(root.querySelector('[role="alert"]')?.textContent).toContain('请输入账号和密码')
    expect(login).not.toHaveBeenCalled()
  })

  it('认证期间禁用表单与角色操作，重复提交只发出一次认证并显示进度', async () => {
    const { root, login } = mountPage()
    const pending = deferred<Me>()
    login.mockReturnValueOnce(pending.promise)
    const username = root.querySelector<HTMLInputElement>('#login-username')!
    const password = root.querySelector<HTMLInputElement>('#login-password')!
    username.value = 'supervisor'
    username.dispatchEvent(new Event('input', { bubbles: true }))
    password.value = 'Super@123456'
    password.dispatchEvent(new Event('input', { bubbles: true }))

    const form = root.querySelector('form')!
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await nextTick()
    const submit = root.querySelector<HTMLButtonElement>('button[type="submit"]')!
    const toggle = root.querySelector<HTMLButtonElement>('.password-toggle')!
    const roleCards = Array.from(root.querySelectorAll<HTMLButtonElement>('.role-card'))
    expect(submit.disabled).toBe(true)
    expect(submit.textContent).toContain('正在验证…')
    expect(form.getAttribute('aria-busy')).toBe('true')
    expect(username.disabled).toBe(true)
    expect(password.disabled).toBe(true)
    expect(toggle.disabled).toBe(true)
    expect(roleCards.every((card) => card.disabled)).toBe(true)
    roleCards[1].click()
    toggle.click()
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await nextTick()
    expect(username.value).toBe('supervisor')
    expect(password.value).toBe('Super@123456')
    expect(password.type).toBe('password')
    expect(login).toHaveBeenCalledTimes(1)

    pending.resolve(makeMe('SUPERVISOR'))
    await flush()
    expect(submit.disabled).toBe(false)
    expect(submit.textContent).toContain('进入工作台')
    expect(form.getAttribute('aria-busy')).toBe('false')
    expect(username.disabled).toBe(false)
    expect(password.disabled).toBe(false)
    expect(toggle.disabled).toBe(false)
    expect(roleCards.every((card) => !card.disabled)).toBe(true)
    expect(mocks.push).toHaveBeenCalledTimes(1)
  })

  it('构建配置关闭演示账号时不渲染角色入口', () => {
    vi.stubEnv('VITE_DEMO_ACCOUNTS', 'false')
    const { root } = mountPage()

    expect(root.querySelector('.demo-accounts')).toBeNull()
    expect(root.querySelector('.workspace-preview')).toBeNull()
    expect(root.querySelector('.role-card')).toBeNull()
    expect(root.textContent).not.toContain('选择一个演示角色')
    expect(root.querySelector<HTMLInputElement>('#login-username')!.value).toBe('')
    expect(root.querySelector<HTMLInputElement>('#login-password')!.value).toBe('')
  })
})

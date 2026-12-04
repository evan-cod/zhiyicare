import { reactive, ref } from 'vue'
import { isNavigationFailure, useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { toast } from '@/ui/composables/toast'

export interface DemoAccount {
  label: string
  username: string
  password: string
  scope: string
}

/** 演示账号仅用于本地验证；生产构建通过 VITE_DEMO_ACCOUNTS=false 关闭。 */
export const demoAccounts: DemoAccount[] = [
  { label: '护理主管', username: 'supervisor', password: 'Super@123456', scope: '全机构业务' },
  { label: '护理员', username: 'caregiver', password: 'Care@123456', scope: '本人任务' },
  { label: '管理员', username: 'admin', password: 'Admin@123456', scope: '系统配置' }
]

/**
 * 登录表单与会话跳转。认证仍由 auth store 和共享 HTTP 客户端完成，
 * 因而不改变同源 Cookie、CSRF 或服务端错误转换语义。
 */
export function useLogin() {
  const auth = useAuthStore()
  const router = useRouter()
  const route = useRoute()
  const loading = ref(false)
  const form = reactive({ username: '', password: '' })
  const errorText = ref('')
  const showDemo = (import.meta.env.VITE_DEMO_ACCOUNTS ?? 'true') !== 'false'

  function fill(account: DemoAccount) {
    form.username = account.username
    form.password = account.password
  }

  async function submit() {
    if (!form.username || !form.password) {
      errorText.value = '请输入账号和密码'
      return
    }
    loading.value = true
    errorText.value = ''
    try {
      await auth.login(form.username.trim(), form.password)
      const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : auth.homePath
      const failure = await router.push(redirect)
      if (isNavigationFailure(failure)) {
        throw new Error('当前账号无法进入该页面，请联系管理员检查首页权限')
      }
    } catch (error: any) {
      errorText.value = error?.message ?? '登录失败'
      toast.error(errorText.value)
    } finally {
      loading.value = false
    }
  }

  return { form, loading, errorText, showDemo, demoAccounts, fill, submit }
}

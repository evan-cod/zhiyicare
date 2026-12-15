import { ref, onMounted, onScopeDispose } from 'vue'
import { dashboardApi, type SystemOverview } from '../api/dashboard'
export function useSystemOverview() {
  const summary = ref<SystemOverview>(),
    pending = ref(false),
    error = ref('')
  let request = 0
  async function load() {
    const current = ++request
    pending.value = true
    error.value = ''
    try {
      const data = await dashboardApi.system()
      if (current === request) summary.value = data
    } catch (e) {
      if (current === request) error.value = e instanceof Error ? e.message : '系统概览加载失败'
    } finally {
      if (current === request) pending.value = false
    }
  }
  onMounted(load)
  onScopeDispose(() => request++)
  return { summary, pending, error, load }
}

import { computed, reactive, ref, onMounted, onScopeDispose } from 'vue'
import { readEvents, type AuditEvent } from './api/audit'
const empty = () => ({ action: '', result: '', start: '', end: '', actorId: '', objectId: '' })
export function useAudit() {
  const query = reactive(empty()),
    rows = ref<AuditEvent[]>([]),
    page = ref(1),
    total = ref(0),
    busy = ref(false),
    error = ref(''),
    selected = ref<AuditEvent>()
  const pages = computed(() => Math.max(1, Math.ceil(total.value / 15)))
  let generation = 0,
    applied = empty()
  async function load(n = 1) {
    const id = ++generation
    error.value = ''
    busy.value = true
    selected.value = undefined
    rows.value = []
    try {
      if (applied.start && applied.end && applied.start > applied.end) throw new Error('开始日期不能晚于结束日期')
      const result = await readEvents(applied, n)
      if (id !== generation) return
      rows.value = result.items
      page.value = result.page
      total.value = result.total
    } catch (e) {
      if (id === generation) error.value = e instanceof Error ? e.message : '操作记录加载失败'
    } finally {
      if (id === generation) busy.value = false
    }
  }
  function search() {
    applied = { ...query }
    return load()
  }
  function reset() {
    Object.assign(query, empty())
    return search()
  }
  onMounted(() => void search())
  onScopeDispose(() => generation++)
  return { query, rows, page, pages, total, busy, error, selected, search, reset, load }
}

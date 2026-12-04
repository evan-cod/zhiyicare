import { computed, onMounted, onScopeDispose, reactive, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { residentsApi, type Resident } from '@/shared/api/residents'
import { residentErrorMessage } from './errors'

/** 档案列表的取数、分页、编辑入口与分配解除逻辑，不依赖任何展示组件。 */
export function useResidentList() {
  const auth = useAuthStore()
  const rows = ref<Resident[]>([])
  const total = ref(0)
  const loading = ref(false)
  const errorText = ref('')
  const query = reactive({ keyword: '', status: '', page: 1, size: 20 })

  const formOpen = ref(false)
  const editing = ref<Resident | null>(null)
  const assignmentBusy = ref('')
  const assignmentError = ref('')

  const canWrite = computed(() => auth.can('resident:write'))
  const canManageAssignments = computed(() => auth.can('assignment:manage'))
  const pageCount = computed(() => Math.max(1, Math.ceil(total.value / query.size)))

  let listRequest = 0
  let assignmentRequest = 0

  async function load() {
    const request = ++listRequest
    const params = { ...query }
    loading.value = true
    errorText.value = ''
    try {
      const result = await residentsApi.list(params)
      if (request !== listRequest) return
      rows.value = result.items
      total.value = result.total
    } catch (error: unknown) {
      if (request === listRequest) errorText.value = residentErrorMessage(error, '老人档案加载失败')
    } finally {
      if (request === listRequest) loading.value = false
    }
  }

  function resetAndLoad() {
    query.page = 1
    return load()
  }

  function changePage(page: number) {
    query.page = Math.max(1, Math.trunc(page))
    return load()
  }

  function openCreate() {
    if (!canWrite.value) return
    editing.value = null
    formOpen.value = true
  }

  function openEdit(resident: Resident) {
    if (!canWrite.value) return
    editing.value = resident
    formOpen.value = true
  }

  function closeForm() {
    formOpen.value = false
  }

  function saved() {
    closeForm()
    return load()
  }

  /** 取消分配仍由页面先确认；这里负责权限、请求竞态和刷新。 */
  async function removeAssignment(resident: Resident, caregiverId: number): Promise<boolean> {
    if (!canManageAssignments.value || assignmentBusy.value) return false
    const request = ++assignmentRequest
    assignmentBusy.value = `${resident.id}:${caregiverId}`
    assignmentError.value = ''
    try {
      await residentsApi.unassign(resident.id, caregiverId)
      if (request !== assignmentRequest) return false
      void load()
      return true
    } catch (error: unknown) {
      if (request === assignmentRequest) assignmentError.value = residentErrorMessage(error, '取消分配失败')
      return false
    } finally {
      if (request === assignmentRequest) assignmentBusy.value = ''
    }
  }

  onMounted(load)
  onScopeDispose(() => {
    listRequest++
    assignmentRequest++
  })

  return {
    rows,
    total,
    loading,
    errorText,
    query,
    formOpen,
    editing,
    assignmentBusy,
    assignmentError,
    canWrite,
    canManageAssignments,
    pageCount,
    load,
    resetAndLoad,
    changePage,
    openCreate,
    openEdit,
    closeForm,
    saved,
    removeAssignment
  }
}

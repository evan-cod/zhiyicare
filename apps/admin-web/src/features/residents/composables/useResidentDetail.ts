import { computed, onScopeDispose, ref, toValue, watch, type MaybeRefOrGetter } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { residentsApi, type Admission, type Caregiver, type Resident } from '@/shared/api/residents'
import { residentErrorMessage } from './errors'

/** 档案详情、独立入住历史与授权护理员分配。路由 ID 变化和卸载都会使旧响应失效。 */
export function useResidentDetail(residentId: MaybeRefOrGetter<number>) {
  const auth = useAuthStore()
  const resident = ref<Resident | null>(null)
  const loading = ref(true)
  const errorText = ref('')

  const admissions = ref<Admission[]>([])
  const admissionsLoading = ref(false)
  const admissionsLoaded = ref(false)
  const admissionsError = ref('')

  const caregivers = ref<Caregiver[]>([])
  const caregiversLoading = ref(false)
  const caregiversError = ref('')

  const assignVisible = ref(false)
  const selectedCaregiver = ref<number | null>(null)
  const assigning = ref(false)
  const assignmentError = ref('')

  const canManageAssignments = computed(() => auth.can('assignment:manage'))
  const currentAdmission = computed(() =>
    admissionsLoaded.value ? (admissions.value.find((admission) => admission.status === 'ACTIVE') ?? null) : null
  )

  let activeId: number | null = null
  let loadRequest = 0
  let admissionRequest = 0
  let caregiverRequest = 0
  let assignmentRequest = 0

  function isCurrent(request: number, latest: number, id: number) {
    return request === latest && id === toValue(residentId)
  }

  function prepareResident(id: number) {
    activeId = id
    resident.value = null
    admissions.value = []
    admissionsLoading.value = false
    admissionsLoaded.value = false
    admissionsError.value = ''
    caregivers.value = []
    caregiversLoading.value = false
    caregiversError.value = ''
    assignVisible.value = false
    selectedCaregiver.value = null
    assigning.value = false
    assignmentError.value = ''
    admissionRequest++
    caregiverRequest++
    assignmentRequest++
  }

  async function loadAdmissions(id = toValue(residentId)) {
    if (!Number.isFinite(id)) return
    const request = ++admissionRequest
    admissionsLoading.value = true
    admissionsLoaded.value = false
    admissionsError.value = ''
    admissions.value = []
    try {
      const result = await residentsApi.admissionHistory(id)
      if (!isCurrent(request, admissionRequest, id)) return
      admissions.value = result
      admissionsLoaded.value = true
    } catch (error: unknown) {
      if (!isCurrent(request, admissionRequest, id)) return
      admissionsError.value = residentErrorMessage(error, '入住记录加载失败')
    } finally {
      if (isCurrent(request, admissionRequest, id)) admissionsLoading.value = false
    }
  }

  async function loadCaregivers(id: number) {
    const request = ++caregiverRequest
    caregiversError.value = ''
    if (!canManageAssignments.value) {
      caregivers.value = []
      caregiversLoading.value = false
      return
    }
    caregiversLoading.value = true
    try {
      const result = await residentsApi.caregivers()
      if (!isCurrent(request, caregiverRequest, id) || !canManageAssignments.value) return
      caregivers.value = result
    } catch (error: unknown) {
      if (!isCurrent(request, caregiverRequest, id)) return
      caregivers.value = []
      caregiversError.value = residentErrorMessage(error, '护理员名单加载失败')
    } finally {
      if (isCurrent(request, caregiverRequest, id)) caregiversLoading.value = false
    }
  }

  async function load() {
    const id = toValue(residentId)
    if (!Number.isFinite(id)) {
      loading.value = false
      errorText.value = '档案编号无效'
      return
    }
    if (activeId !== id) prepareResident(id)
    const request = ++loadRequest
    loading.value = true
    errorText.value = ''
    try {
      const result = await residentsApi.get(id)
      if (!isCurrent(request, loadRequest, id)) return
      resident.value = result
      // 入住历史独立加载、独立失败和重试，不被护理员选项或详情请求拖住。
      void loadAdmissions(id)
      void loadCaregivers(id)
    } catch (error: unknown) {
      if (isCurrent(request, loadRequest, id)) errorText.value = residentErrorMessage(error, '老人档案加载失败')
    } finally {
      if (isCurrent(request, loadRequest, id)) loading.value = false
    }
  }

  function openAssign() {
    if (!canManageAssignments.value || !resident.value) return
    selectedCaregiver.value = null
    assignmentError.value = ''
    assignVisible.value = true
  }

  function closeAssign() {
    assignmentRequest++
    assignVisible.value = false
    selectedCaregiver.value = null
    assigning.value = false
    assignmentError.value = ''
  }

  async function assignCaregiver(): Promise<boolean> {
    const caregiverId = selectedCaregiver.value
    const id = toValue(residentId)
    if (!canManageAssignments.value || !resident.value || !caregiverId || assigning.value) return false
    const request = ++assignmentRequest
    assigning.value = true
    assignmentError.value = ''
    try {
      await residentsApi.assign(id, caregiverId)
      if (!isCurrent(request, assignmentRequest, id)) return false
      assignVisible.value = false
      selectedCaregiver.value = null
      void load()
      return true
    } catch (error: unknown) {
      if (isCurrent(request, assignmentRequest, id)) {
        assignmentError.value = residentErrorMessage(error, '护理员分配失败')
      }
      return false
    } finally {
      if (isCurrent(request, assignmentRequest, id)) assigning.value = false
    }
  }

  watch(
    () => toValue(residentId),
    () => {
      loadRequest++
      void load()
    },
    { immediate: true }
  )

  watch(canManageAssignments, (allowed) => {
    if (!allowed) {
      caregiverRequest++
      caregivers.value = []
      caregiversLoading.value = false
      caregiversError.value = ''
      closeAssign()
    } else if (activeId !== null && resident.value) {
      void loadCaregivers(activeId)
    }
  })

  onScopeDispose(() => {
    loadRequest++
    admissionRequest++
    caregiverRequest++
    assignmentRequest++
  })

  return {
    resident,
    loading,
    errorText,
    admissions,
    admissionsLoading,
    admissionsLoaded,
    admissionsError,
    currentAdmission,
    caregivers,
    caregiversLoading,
    caregiversError,
    assignVisible,
    selectedCaregiver,
    assigning,
    assignmentError,
    canManageAssignments,
    load,
    loadAdmissions,
    openAssign,
    closeAssign,
    assignCaregiver
  }
}

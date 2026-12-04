import { computed, onScopeDispose, reactive, ref, toValue, watch, type MaybeRefOrGetter } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { residentsApi, type Resident } from '@/shared/api/residents'
import { residentErrorMessage } from './errors'

export interface ResidentFormState {
  name: string
  gender: Resident['gender']
  birthDate: string
  idCard: string
  phone: string
  contactName: string
  contactPhone: string
  contactRelation: string
  careLevel: NonNullable<Resident['careLevel']>
  healthNotes: string
  allergyNotes: string
}

export type ResidentSaveResult = 'created' | 'updated'

export function createResidentFormState(resident: Resident | null = null): ResidentFormState {
  return {
    name: resident?.name ?? '',
    gender: resident?.gender ?? 'FEMALE',
    birthDate: resident?.birthDate ?? '',
    // 脱敏证件号绝不当成可编辑原值回显；留空表示不修改。
    idCard: '',
    phone: resident?.phone ?? '',
    contactName: resident?.contactName ?? '',
    contactPhone: resident?.contactPhone ?? '',
    contactRelation: resident?.contactRelation ?? '',
    careLevel: resident?.careLevel ?? '',
    healthNotes: resident?.healthNotes ?? '',
    allergyNotes: resident?.allergyNotes ?? ''
  }
}

export function validateResidentForm(form: ResidentFormState) {
  return {
    name: form.name.trim() ? '' : '请输入姓名',
    gender: form.gender ? '' : '请选择性别'
  }
}

/** 保持现有创建/更新接口载荷语义，并在编辑时携带乐观锁版本。 */
export function buildResidentPayload(form: ResidentFormState, resident: Resident | null): Record<string, unknown> {
  const payload: Record<string, unknown> = {
    name: form.name,
    gender: form.gender,
    birthDate: form.birthDate || undefined,
    phone: form.phone || undefined,
    contactName: form.contactName || undefined,
    contactPhone: form.contactPhone || undefined,
    contactRelation: form.contactRelation || undefined,
    careLevel: form.careLevel || undefined,
    healthNotes: form.healthNotes || undefined,
    allergyNotes: form.allergyNotes || undefined
  }
  if (form.idCard) payload.idCard = form.idCard
  if (resident) payload.version = resident.version
  return payload
}

export function useResidentForm(open: MaybeRefOrGetter<boolean>, resident: MaybeRefOrGetter<Resident | null>) {
  const auth = useAuthStore()
  const form = reactive(createResidentFormState())
  const fieldErrors = reactive({ name: '', gender: '' })
  const saving = ref(false)
  const errorText = ref('')
  const canWrite = computed(() => auth.can('resident:write'))
  let saveRequest = 0

  function reset() {
    Object.assign(form, createResidentFormState(toValue(resident)))
    fieldErrors.name = ''
    fieldErrors.gender = ''
    errorText.value = ''
  }

  function cancel() {
    saveRequest++
    saving.value = false
    errorText.value = ''
  }

  async function submit(): Promise<ResidentSaveResult | null> {
    if (saving.value) return null
    if (!canWrite.value) {
      errorText.value = '没有维护老人档案的权限'
      return null
    }
    Object.assign(fieldErrors, validateResidentForm(form))
    if (fieldErrors.name || fieldErrors.gender) return null

    const currentResident = toValue(resident)
    const request = ++saveRequest
    saving.value = true
    errorText.value = ''
    try {
      const payload = buildResidentPayload(form, currentResident)
      if (currentResident) {
        await residentsApi.update(currentResident.id, payload)
      } else {
        await residentsApi.create(payload)
      }
      if (request !== saveRequest || !toValue(open)) return null
      return currentResident ? 'updated' : 'created'
    } catch (error: unknown) {
      if (request === saveRequest && toValue(open)) {
        errorText.value = residentErrorMessage(error, '档案保存失败')
      }
      return null
    } finally {
      if (request === saveRequest) saving.value = false
    }
  }

  watch(
    [() => toValue(open), () => toValue(resident)],
    ([isOpen]) => {
      saveRequest++
      saving.value = false
      if (isOpen) reset()
    },
    { immediate: true }
  )

  onScopeDispose(() => {
    saveRequest++
  })

  return { form, fieldErrors, saving, errorText, canWrite, reset, cancel, submit }
}

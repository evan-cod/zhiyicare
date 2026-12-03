<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { residentsApi, type Resident } from '../api/residents'

const props = defineProps<{ modelValue: boolean; resident: Resident | null }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; saved: [] }>()

const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v)
})

const saving = ref(false)
const formRef = ref()
const form = reactive({
  name: '', gender: 'FEMALE', birthDate: '', idCard: '', phone: '',
  contactName: '', contactPhone: '', contactRelation: '',
  careLevel: '', healthNotes: '', allergyNotes: ''
})

const rules = {
  name: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  gender: [{ required: true, message: '请选择性别', trigger: 'change' }]
}

watch(() => props.modelValue, (open) => {
  if (!open) return
  const r = props.resident
  form.name = r?.name ?? ''
  form.gender = r?.gender ?? 'FEMALE'
  form.birthDate = r?.birthDate ?? ''
  form.phone = r?.phone ?? ''
  form.contactName = r?.contactName ?? ''
  form.contactPhone = r?.contactPhone ?? ''
  form.contactRelation = r?.contactRelation ?? ''
  form.careLevel = r?.careLevel ?? ''
  form.healthNotes = r?.healthNotes ?? ''
  form.allergyNotes = r?.allergyNotes ?? ''
  form.idCard = ''
})

async function submit() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    const payload: Record<string, unknown> = {
      name: form.name, gender: form.gender, birthDate: form.birthDate || undefined,
      phone: form.phone || undefined, contactName: form.contactName || undefined,
      contactPhone: form.contactPhone || undefined, contactRelation: form.contactRelation || undefined,
      careLevel: form.careLevel || undefined, healthNotes: form.healthNotes || undefined,
      allergyNotes: form.allergyNotes || undefined
    }
    if (form.idCard) payload.idCard = form.idCard
    if (props.resident) {
      payload.version = props.resident.version
      await residentsApi.update(props.resident.id, payload)
      ElMessage.success('档案已更新')
    } else {
      await residentsApi.create(payload)
      ElMessage.success('档案已创建')
    }
    visible.value = false
    emit('saved')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="resident ? '编辑档案' : '新建档案'" width="620px" destroy-on-close>
    <el-form ref="formRef" :model="form" :rules="rules" label-width="86px">
      <el-row :gutter="16">
        <el-col :span="12">
          <el-form-item label="姓名" prop="name"><el-input v-model="form.name" /></el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="性别" prop="gender">
            <el-select v-model="form.gender" style="width: 100%">
              <el-option label="女" value="FEMALE" />
              <el-option label="男" value="MALE" />
              <el-option label="其他" value="OTHER" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="出生日期"><el-date-picker v-model="form.birthDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="身份证号">
            <el-input v-model="form.idCard" :placeholder="resident?.idCardMasked ?? '仅存脱敏展示，不回显原值'" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="联系电话"><el-input v-model="form.phone" /></el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="护理等级">
            <el-select v-model="form.careLevel" clearable style="width: 100%">
              <el-option label="高护理" value="HIGH" />
              <el-option label="中护理" value="MEDIUM" />
              <el-option label="低护理" value="LOW" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="联系人"><el-input v-model="form.contactName" /></el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="关系"><el-input v-model="form.contactRelation" /></el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="联系电话"><el-input v-model="form.contactPhone" /></el-form-item>
        </el-col>
      </el-row>
      <el-form-item label="健康备注">
        <el-input v-model="form.healthNotes" type="textarea" :rows="2" maxlength="1000" show-word-limit />
      </el-form-item>
      <el-form-item label="过敏信息">
        <el-input v-model="form.allergyNotes" type="textarea" :rows="2" maxlength="500" show-word-limit />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
    </template>
  </el-dialog>
</template>

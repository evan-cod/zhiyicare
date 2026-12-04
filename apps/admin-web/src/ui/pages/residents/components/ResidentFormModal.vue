<script setup lang="ts">
import { useResidentForm } from '@/features/residents/composables/useResidentForm'
import type { Resident } from '@/shared/api/residents'
import UiModal from '@/ui/components/UiModal.vue'
import { toast } from '@/ui/composables/toast'
const props = defineProps<{ modelValue: boolean; resident: Resident | null }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; saved: [] }>()
const { form, fieldErrors, saving, errorText, cancel, submit } = useResidentForm(
  () => props.modelValue,
  () => props.resident
)
function close() {
  if (saving.value) return
  cancel()
  emit('update:modelValue', false)
}
async function save() {
  if (await submit()) {
    toast.success(props.resident ? '档案已更新' : '档案已建立')
    emit('saved')
  }
}
</script>
<template>
  <UiModal
    :model-value="modelValue"
    :title="resident ? '编辑老人档案' : '建立老人档案'"
    width="760px"
    :busy="saving"
    @update:model-value="close"
  >
    <form class="resident-form" @submit.prevent="save">
      <div v-if="errorText" class="error-state" role="alert">{{ errorText }}</div>
      <div class="form-grid">
        <label class="field"
          >姓名 <span class="required">*</span
          ><input v-model="form.name" autofocus autocomplete="off" required placeholder="请输入姓名" /><small
            v-if="fieldErrors.name"
            class="required"
            >{{ fieldErrors.name }}</small
          ></label
        >
        <label class="field"
          >性别<select v-model="form.gender">
            <option value="FEMALE">女</option>
            <option value="MALE">男</option>
            <option value="OTHER">其他 / 未说明</option>
          </select></label
        >
        <label class="field">出生日期<input v-model="form.birthDate" type="date" /></label>
        <label class="field"
          >护理等级<select v-model="form.careLevel">
            <option value="">尚未设置</option>
            <option value="LOW">低护理</option>
            <option value="MEDIUM">中护理</option>
            <option value="HIGH">高护理</option>
          </select></label
        >
        <label class="field"
          >证件号码<input
            v-model="form.idCard"
            :placeholder="resident ? '留空保留原证件号' : '选填'"
            autocomplete="off"
        /></label>
        <label class="field">联系电话<input v-model="form.phone" type="tel" placeholder="老人联系电话" /></label>
      </div>
      <h3>紧急联系人</h3>
      <div class="form-grid">
        <label class="field">联系人姓名<input v-model="form.contactName" placeholder="姓名" /></label>
        <label class="field">联系电话<input v-model="form.contactPhone" type="tel" placeholder="联系电话" /></label>
        <label class="field">与老人关系<input v-model="form.contactRelation" placeholder="如：子女、配偶" /></label>
      </div>
      <label class="field"
        >健康备注<textarea v-model="form.healthNotes" rows="3" placeholder="记录已经确认的健康情况及照护重点" />
      </label>
      <label class="field"
        >过敏与注意事项<textarea v-model="form.allergyNotes" rows="2" placeholder="记录已知过敏信息" />
      </label>
      <footer class="form-actions">
        <button type="button" class="btn" :disabled="saving" @click="close">取消</button
        ><button class="btn primary" :disabled="saving">{{ saving ? '正在保存…' : '保存档案' }}</button>
      </footer>
    </form>
  </UiModal>
</template>
<style scoped>
.resident-form {
  display: grid;
  gap: 16px;
}
.resident-form h3 {
  font-size: 15px;
  margin: 4px 0 0;
}
.required {
  color: var(--ui-danger);
}
.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
  border-top: 1px solid var(--ui-border);
  padding-top: 20px;
}
</style>

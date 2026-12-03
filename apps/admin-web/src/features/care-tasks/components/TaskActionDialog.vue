<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { careTasksApi, type TaskView } from '../api/careTasks'

const props = defineProps<{ modelValue: boolean; task: TaskView | null }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; done: [] }>()

const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v)
})

const result = ref('NORMAL')
const note = ref('')
const submitting = ref(false)

watch(() => props.modelValue, (open) => {
  if (open) {
    result.value = 'NORMAL'
    note.value = ''
  }
})

async function submit() {
  if (!props.task) return
  submitting.value = true
  try {
    if (props.task.status === 'PENDING') await careTasksApi.start(props.task.id)
    await careTasksApi.complete(props.task.id, result.value, note.value || undefined)
    ElMessage.success('任务已完成')
    visible.value = false
    emit('done')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '提交失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="执行护理任务" width="460px">
    <el-form label-width="86px">
      <el-form-item label="任务">
        <span>{{ task?.residentName }} · {{ task?.careItemName }}</span>
      </el-form-item>
      <el-form-item label="执行结果">
        <el-radio-group v-model="result">
          <el-radio value="NORMAL">正常</el-radio>
          <el-radio value="ABNORMAL">异常</el-radio>
          <el-radio value="NEEDS_FOLLOW_UP">需跟进</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="记录说明">
        <el-input v-model="note" type="textarea" :rows="3" maxlength="500" show-word-limit
                  placeholder="如：血压 128/82，进食正常" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">提交完成</el-button>
    </template>
  </el-dialog>
</template>

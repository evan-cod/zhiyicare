<script setup lang="ts">
import type { MetricInput, ReportInput } from '@/features/reports/api/reports'
import type { ReportDraftFile } from '@/features/reports/composables/useReportInput'
import { formatBytes } from '@/shared/types'
import UiIcon from '@/ui/components/UiIcon.vue'
const props = defineProps<{
  manualText: string
  metrics: MetricInput[]
  files: ReportDraftFile[]
  editable: boolean
  uploading: boolean
  uploadError: string
  uploadNotice: string
  persisted?: ReportInput
  archived?: boolean
  revision: number
}>()
const emit = defineEmits<{
  'update:manualText': [value: string]
  'update:metrics': [value: MetricInput[]]
  'update:files': [value: ReportDraftFile[]]
  upload: [file: File]
}>()
function addMetric() {
  emit('update:metrics', [...props.metrics, { name: '', rawValue: '', unit: '', referenceText: '' }])
}
function updateMetric(index: number, key: keyof MetricInput, value: string) {
  emit(
    'update:metrics',
    props.metrics.map((item, i) => (i === index ? { ...item, [key]: value } : item))
  )
}
function chooseFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (file) emit('upload', file)
  input.value = ''
}
</script>
<template>
  <section class="report-input panel">
    <div class="panel-head">
      <div>
        <h2>{{ archived ? '补充报告资料' : '报告原始资料' }}</h2>
      </div>
      <span class="badge">{{ editable ? '可编辑' : '只读' }}</span>
    </div>
    <div v-if="archived && persisted" class="archived-input">
      <details>
        <summary>查看第 {{ persisted.revision }} 版已提交资料</summary>
        <p class="original-text">{{ persisted.manualText || '未填写文字原文' }}</p>
        <a
          v-for="file in persisted.files"
          :key="file.fileId"
          :href="`/api/v1/files/${file.fileId}/content`"
          target="_blank"
          rel="noopener"
          >{{ file.originalName }} · {{ formatBytes(file.sizeBytes) }}</a
        >
      </details>
    </div>
    <label class="field"
      >报告原文<textarea
        id="report-manual-text"
        :value="editable ? manualText : persisted?.manualText || manualText"
        :disabled="!editable"
        rows="6"
        placeholder="粘贴体检报告原文，保留数值、单位与参考范围。"
        @input="emit('update:manualText', ($event.target as HTMLTextAreaElement).value)"
      ></textarea>
    </label>
    <div v-if="editable" class="metrics-editor">
      <div class="section-label">
        <h3>手动录入指标</h3>
        <button class="btn small soft" type="button" @click="addMetric">
          <UiIcon name="plus" :size="15" />添加指标
        </button>
      </div>
      <p v-if="!metrics.length" class="muted metrics-empty">可以补充需要分析的指标名称、数值、单位和参考范围。</p>
      <div v-for="(metric, index) in metrics" :key="index" class="metric-row">
        <input
          :value="metric.name"
          :aria-label="`指标 ${index + 1} 名称`"
          placeholder="指标名称"
          @input="updateMetric(index, 'name', ($event.target as HTMLInputElement).value)"
        /><input
          :value="metric.rawValue"
          :aria-label="`指标 ${index + 1} 数值`"
          placeholder="数值"
          @input="updateMetric(index, 'rawValue', ($event.target as HTMLInputElement).value)"
        /><input
          :value="metric.unit"
          :aria-label="`指标 ${index + 1} 单位`"
          placeholder="单位"
          @input="updateMetric(index, 'unit', ($event.target as HTMLInputElement).value)"
        /><input
          :value="metric.referenceText"
          :aria-label="`指标 ${index + 1} 参考范围`"
          placeholder="参考范围"
          @input="updateMetric(index, 'referenceText', ($event.target as HTMLInputElement).value)"
        /><button
          class="btn icon-btn small"
          type="button"
          :aria-label="`删除指标 ${index + 1}`"
          @click="
            emit(
              'update:metrics',
              metrics.filter((_, i) => i !== index)
            )
          "
        >
          <UiIcon name="close" :size="16" />
        </button>
      </div>
    </div>
    <div class="files-section">
      <div class="section-label">
        <h3>原始附件</h3>
        <label v-if="editable" class="btn small" :class="{ disabled: uploading }"
          ><UiIcon name="upload" :size="16" />{{ uploading ? '正在上传…' : '上传文件'
          }}<input type="file" accept=".pdf,.png,.jpg,.jpeg,.txt,.md" :disabled="uploading" @change="chooseFile"
        /></label>
      </div>
      <p v-if="editable" class="attachment-tip muted">
        单个文件不超过 20 MiB。PDF / 图片暂不自动识别，请同时提供原文或指标。
      </p>
      <div class="file-list">
        <div v-for="file in editable ? files : persisted?.files || files" :key="file.fileId" class="file-row">
          <UiIcon name="file" :size="18" /><a
            :href="`/api/v1/files/${file.fileId}/content`"
            target="_blank"
            rel="noopener"
            >{{ file.originalName }}</a
          ><small>{{ formatBytes(file.sizeBytes) }}</small
          ><button
            v-if="editable"
            class="btn icon-btn small"
            :aria-label="`移除附件${file.originalName}`"
            @click="
              emit(
                'update:files',
                files.filter((f) => f.fileId !== file.fileId)
              )
            "
          >
            <UiIcon name="close" :size="14" />
          </button>
        </div>
        <p v-if="!(editable ? files : persisted?.files || files).length" class="muted">暂无附件</p>
      </div>
      <p
        v-if="uploadError || uploadNotice"
        class="upload-message"
        :class="{ 'is-error': !!uploadError }"
        :role="uploadError ? 'alert' : 'status'"
      >
        {{ uploadError || uploadNotice }}
      </p>
    </div>
  </section>
</template>
<style scoped>
.report-input {
  padding: 20px;
}
.report-input .panel-head {
  padding: 0;
  margin-bottom: 16px;
}
.panel-head h2 {
  font-size: 18px;
  margin: 0;
  font-weight: 700;
}
.metrics-editor,
.files-section {
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px dashed var(--ui-border);
}
.section-label {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  margin-bottom: 14px;
}
.section-label h3 {
  font-weight: 700;
  font-size: 15px;
  margin: 0;
}
.metrics-empty,
.attachment-tip,
.file-list > p {
  font-size: 12px;
  line-height: 1.65;
}
.metric-row {
  display: grid;
  grid-template-columns: 1.3fr 0.8fr 0.8fr 1.1fr auto;
  gap: 8px;
  margin-top: 10px;
}
.metric-row input {
  width: 100%;
  min-width: 0;
  font-size: 12px;
}
.section-label input[type='file'] {
  position: absolute;
  opacity: 0;
  width: 1px;
  height: 1px;
}
.section-label label:focus-within {
  outline: 3px solid var(--ui-glass);
}
.file-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  transition:
    background var(--ui-motion-fast),
    border-color var(--ui-motion-fast);
  border: 1px solid var(--ui-border);
  border-radius: 12px;
  margin-top: 8px;
  font-size: 13px;
}
.file-row:is(:hover, :focus-within) {
  background: var(--ui-soft);
  border-color: var(--ui-glass);
}
.section-label label:not(.disabled) {
  cursor: pointer;
}
.section-label label.disabled {
  cursor: not-allowed;
}
.file-row > a {
  color: var(--ui-ink);
  text-decoration: none;
  overflow-wrap: anywhere;
}
.file-row small {
  color: var(--ui-muted);
  margin-left: auto;
  white-space: nowrap;
}
.file-row > svg {
  color: var(--ui-blue);
  flex: none;
}
.upload-message {
  font-size: 12px;
  color: var(--ui-success);
}
.upload-message.is-error {
  color: var(--ui-danger);
}
.archived-input {
  padding: 12px 14px;
  background: var(--ui-cream);
  border-radius: 14px;
  margin-bottom: 16px;
  font-size: 13px;
}
.archived-input summary {
  cursor: pointer;
}
.archived-input a {
  display: block;
  margin-top: 8px;
  color: var(--ui-blue);
}
.original-text {
  white-space: pre-wrap;
  line-height: 1.65;
  font-size: 12px;
}
.report-input textarea:disabled {
  opacity: 1;
  color: var(--ui-muted);
  background: var(--ui-cream);
}
@media (max-width: 700px) {
  .metric-row {
    grid-template-columns: 1fr 1fr;
  }
  .report-input {
    padding: 20px;
  }
}
</style>

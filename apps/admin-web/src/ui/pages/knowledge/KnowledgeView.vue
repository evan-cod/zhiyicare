<script setup lang="ts">
import { vSlidingSelection } from '@/ui/composables/interaction'
/* global HTMLSelectElement */
import { computed, reactive, ref, watch } from 'vue'
import {
  useKnowledgeWorkspace,
  type KnowledgeEditDraft,
  type KnowledgeUploadFailure
} from '@/features/knowledge/composables/useKnowledgeWorkspace'
import { knowledgeCategoryLabels } from '@/features/knowledge/composables/useKnowledgeLibrary'
import { renderKnowledgeMarkdown } from '@/shared/utils/markdown'
import { formatDateTime } from '@/shared/types'
import { documentStatus, ingestStatus, publishStatus } from '@/shared/constants/status'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
import UiDrawer from '@/ui/components/UiDrawer.vue'
import UiModal from '@/ui/components/UiModal.vue'
import { toast } from '@/ui/composables/toast'
const workspace = useKnowledgeWorkspace()
const {
  canRead,
  canManage,
  creating,
  uploading,
  preparingEdit,
  savingEdit,
  deleting,
  unpublishing,
  versionMutationId
} = workspace
const library = reactive(workspace.library)
const reader = reactive(workspace.reader)
const documentHtml = computed(() => renderKnowledgeMarkdown(reader.contentHtmlSource))
const createOpen = ref(false)
const uploadOpen = ref(false)
const dragActive = ref(false)
const editOpen = ref(false)
const formError = ref('')
const actionError = ref('')
watch(
  () => reader.detail?.id,
  () => {
    actionError.value = ''
  }
)
const createForm = reactive({ title: '', description: '', category: 'SOP', sourceText: '' })
const uploadCategory = ref('SOP')
const files = ref<File[]>([])
const failures = ref<KnowledgeUploadFailure[]>([])
const editDraft = ref<KnowledgeEditDraft | null>(null)
const editText = ref('')
const summaryAvailable = computed(() => !library.loading && (!library.error || library.documents.length > 0))
const totalChunks = computed(() => library.documents.reduce((total, document) => total + document.chunkCount, 0))
function message(error: unknown) {
  return error instanceof Error ? error.message : '操作失败，请重试'
}
function startCreate() {
  formError.value = ''
  Object.assign(createForm, { title: '', description: '', category: 'SOP', sourceText: '' })
  createOpen.value = true
}
function startUpload() {
  formError.value = ''
  files.value = []
  failures.value = []
  dragActive.value = false
  uploadOpen.value = true
}
async function create() {
  if (creating.value) return
  if (!createForm.title.trim() || !createForm.sourceText.trim()) {
    formError.value = '请填写文档标题和正文'
    return
  }
  formError.value = ''
  try {
    await workspace.createDocument({
      title: createForm.title.trim(),
      description: createForm.description.trim(),
      category: createForm.category,
      sourceText: createForm.sourceText
    })
    createOpen.value = false
    toast.success('文档已提交，索引完成后自动发布')
  } catch (error) {
    formError.value = message(error)
  }
}
function selectFiles(event: Event) {
  const input = event.target as HTMLInputElement
  stageFiles(input.files)
  input.value = ''
}
function stageFiles(selection?: globalThis.FileList | null) {
  dragActive.value = false
  if (uploading.value || !selection?.length) return
  files.value = Array.from(selection)
  failures.value = []
  formError.value = ''
}
async function upload() {
  if (uploading.value || !files.value.length) return
  formError.value = ''
  try {
    const result = await workspace.uploadDocuments(files.value, uploadCategory.value)
    failures.value = result.failures
    files.value = result.failures.map((item) => item.file)
    if (result.accepted) toast.success(`已提交 ${result.accepted} 份文档，索引完成后自动发布`)
    if (!result.failures.length) uploadOpen.value = false
  } catch (error) {
    formError.value = message(error)
  }
}
async function startEdit() {
  if (preparingEdit.value) return
  actionError.value = ''
  formError.value = ''
  try {
    const draft = await workspace.prepareEdit()
    if (draft) {
      editDraft.value = draft
      editText.value = draft.sourceText
      editOpen.value = true
    }
  } catch (error) {
    actionError.value = message(error)
  }
}
async function saveEdit() {
  if (savingEdit.value || !editDraft.value) return
  if (!editText.value.trim()) {
    formError.value = '请填写文档正文'
    return
  }
  formError.value = ''
  try {
    await workspace.saveEdit(editDraft.value, editText.value)
    editOpen.value = false
    toast.success('新版本已保存，索引完成后自动发布')
  } catch (error) {
    formError.value = message(error)
  }
}
async function perform(action: () => Promise<void>, success: string) {
  actionError.value = ''
  try {
    await action()
    toast.success(success)
  } catch (error) {
    actionError.value = message(error)
    toast.error(actionError.value)
  }
}
function unpublish() {
  if (reader.detail && window.confirm('下线后问答将不再检索该文档，确认继续？'))
    void perform(() => workspace.unpublishDocument(reader.detail!.id), '文档已下线')
}
function remove() {
  const document = reader.detail
  if (document && window.confirm(`删除「${document.title}」及其所有版本？`))
    void perform(() => workspace.deleteDocument(document.id), '文档已删除')
}
function changeVersion(event: Event) {
  void reader.loadContent(Number((event.target as HTMLSelectElement).value))
}
</script>

<template>
  <div class="page-stack knowledge-page">
    <header class="page-heading">
      <div>
        <h1>知识库</h1>
        <p>查阅护理规范、机构制度与培训资料。</p>
      </div>
      <div v-if="canManage" class="toolbar">
        <button type="button" class="btn" @click="startCreate"><UiIcon name="plus" :size="16" /> 粘贴正文</button
        ><button type="button" class="btn primary" @click="startUpload">
          <UiIcon name="upload" :size="16" /> 上传文档
        </button>
      </div>
    </header>
    <p v-if="!canRead" class="error-state">当前账号没有知识库访问权限。</p>
    <template v-else>
      <section class="knowledge-overview">
        <div class="knowledge-intro">
          <div class="library-mark"><UiIcon name="book" :size="32" /></div>
          <div>
            <h2>文档概况</h2>
            <p>已发布文档可供护理助手检索。</p>
          </div>
        </div>
        <div class="knowledge-count">
          <strong>{{ summaryAvailable ? library.documents.length : '—' }}</strong><span>全部文档</span>
        </div>
        <div class="knowledge-count">
          <strong>{{ summaryAvailable ? library.publishedCount : '—' }}</strong><span>已发布</span>
        </div>
        <div class="knowledge-count">
          <strong>{{ summaryAvailable ? totalChunks : '—' }}</strong><span>检索片段</span>
        </div>
      </section>
      <div class="library-controls">
        <div v-sliding-selection class="tabs" role="group" aria-label="资料分类">
          <button
            :aria-pressed="library.categoryFilter === 'ALL'"
            :class="{ active: library.categoryFilter === 'ALL' }"
            @click="library.categoryFilter = 'ALL'"
          >
            全部资料</button
          ><button
            v-for="(label, category) in knowledgeCategoryLabels"
            :key="category"
            :aria-pressed="library.categoryFilter === category"
            :class="{ active: library.categoryFilter === category }"
            @click="library.categoryFilter = category"
          >
            {{ label }}
          </button>
        </div>
        <span v-if="library.indexingCount" class="indexing-note">{{ library.indexingCount }} 份文档正在建立索引</span>
      </div>
      <section class="panel library-panel">
        <div class="panel-head">
          <div>
            <h2>
              文档目录 <span class="document-count">{{ library.filteredDocuments.length }}</span>
            </h2>
          </div>
          <div class="toolbar">
            <div class="knowledge-search">
              <UiIcon name="search" :size="16" /><input
                v-model="library.query"
                type="search"
                placeholder="搜索标题或分类"
                aria-label="搜索知识文档"
              />
            </div>
            <select v-model="library.statusFilter" aria-label="文档发布状态">
              <option value="ALL">全部状态</option>
              <option value="PUBLISHED">已发布</option>
              <option value="DRAFT">草稿</option>
              <option value="UNPUBLISHED">已下线</option></select
            ><button
              class="btn icon-btn"
              type="button"
              aria-label="刷新文档"
              :disabled="library.loading"
              @click="library.load()"
            >
              <UiIcon name="refresh" :size="17" />
            </button>
          </div>
        </div>
        <div v-if="library.hasFilters" class="filter-summary">
          <span>找到 {{ library.filteredDocuments.length }} 份资料</span
          ><button type="button" @click="library.resetFilters">清除筛选</button>
        </div>
        <div v-if="library.error" class="error-state" role="alert">
          {{ library.error }}<button class="btn small" @click="library.load()">重试</button>
        </div>
        <div v-else-if="library.loading" class="empty-state" role="status" aria-busy="true">正在读取文档目录…</div>
        <div v-else-if="!library.filteredDocuments.length" class="empty-state">
          <UiIcon name="book" :size="34" />
          <h3>{{ library.hasFilters ? '没有找到匹配的资料' : '暂无知识文档' }}</h3>
          <p>{{ library.hasFilters ? '试试其他关键词或清除筛选。' : '上传文档或粘贴正文后即可建立知识库。' }}</p>
        </div>
        <div v-else class="table-wrap">
          <table class="knowledge-table">
            <thead>
              <tr>
                <th>文档名称</th>
                <th>分类</th>
                <th>发布状态</th>
                <th>检索片段</th>
                <th>更新时间</th>
                <th><span class="sr-only">操作</span></th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="document in library.filteredDocuments" :key="document.id">
                <td>
                  <div class="document-identity">
                    <span class="document-icon"><UiIcon name="file" :size="21" /></span>
                    <div>
                      <button type="button" class="document-title" @click="reader.openDetail(document)">
                        {{ document.title }}</button><span class="document-version">{{
                        document.activeVersionNo ? `当前版本 v${document.activeVersionNo}` : '尚未发布'
                      }}</span>
                    </div>
                  </div>
                </td>
                <td>
                  <span class="category-label">{{
                    knowledgeCategoryLabels[document.category] || document.category
                  }}</span>
                </td>
                <td>
                  <UiStatus :map="documentStatus" :value="document.status" />
                  <div
                    v-if="canManage && document.latestIngestStatus && document.latestIngestStatus !== 'READY'"
                    class="ingest-indicator"
                  >
                    <UiStatus :map="ingestStatus" :value="document.latestIngestStatus" />
                  </div>
                </td>
                <td>{{ document.chunkCount }}</td>
                <td class="muted">{{ formatDateTime(document.updatedAt) }}</td>
                <td>
                  <button
                    class="btn icon-btn open-document"
                    type="button"
                    :aria-label="`阅读${document.title}`"
                    @click="reader.openDetail(document)"
                  >
                    <UiIcon name="arrow-up-right" :size="20" />
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>
    <UiDrawer :open="reader.detailVisible" title="文档阅读" width="850px" @close="reader.closeDetail()">
      <div v-if="reader.detailLoading" class="empty-state" role="status" aria-busy="true">正在读取文档…</div>
      <p v-if="reader.detailError" class="error-state">{{ reader.detailError }}</p>
      <template v-if="reader.detail"
        ><div class="reader-heading">
          <span class="category-label">{{
            knowledgeCategoryLabels[reader.detail.category] || reader.detail.category
          }}</span>
          <h2 class="detail-title">{{ reader.detail.title }}</h2>
          <p v-if="reader.detail.description" class="muted">{{ reader.detail.description }}</p>
          <div class="reader-meta">
            <UiStatus :map="documentStatus" :value="reader.detail.status" /><span>{{ reader.wordCount }} 字</span
            ><span>{{ formatDateTime(reader.detail.updatedAt) }}</span>
          </div>
        </div>
        <div class="reader-toolbar">
          <div v-sliding-selection class="tabs" role="group" aria-label="文档视图">
            <button
              :aria-pressed="reader.activeTab === 'content'"
              :class="{ active: reader.activeTab === 'content' }"
              @click="reader.activeTab = 'content'"
            >
              阅读全文</button
            ><button
              v-if="canManage"
              :aria-pressed="reader.activeTab === 'versions'"
              :class="{ active: reader.activeTab === 'versions' }"
              @click="reader.activeTab = 'versions'"
            >
              版本管理
            </button>
          </div>
          <a
            v-if="reader.content?.hasFile"
            class="btn small"
            :href="`/api/v1/knowledge/versions/${reader.content.versionId}/file/content`"
            download
            ><UiIcon name="download" :size="16" />下载原件</a
          >
          <button v-if="canManage" class="btn soft small" :disabled="preparingEdit" @click="startEdit">
            {{ preparingEdit ? '正在准备…' : '编辑正文' }}
          </button>
        </div>
        <p v-if="actionError" class="error-state" role="alert">{{ actionError }}</p>
        <div v-if="reader.activeTab === 'content'" class="reader-tab-enter">
          <div v-if="canManage && reader.detail.versions.length" class="version-selector">
            <label for="knowledge-version">阅读版本</label
            ><select
              id="knowledge-version"
              :value="reader.selectedVersionId"
              aria-label="选择文档版本"
              @change="changeVersion"
            >
              <option v-for="version in reader.detail.versions" :key="version.id" :value="version.id">
                v{{ version.versionNo
                }}{{ version.id === reader.detail.activeVersionId ? ' · 当前发布版' : ' · 历史 / 未发布' }}
              </option>
            </select>
          </div>
          <p v-if="reader.contentLoading" class="empty-state" role="status" aria-busy="true">正文加载中…</p>
          <div v-else-if="reader.contentError" class="error-state">
            {{ reader.contentError
            }}<button class="btn small" @click="reader.loadContent(reader.selectedVersionId)">重新加载</button>
          </div>
          <!-- eslint-disable vue/no-v-html -- documentHtml is sanitized by renderKnowledgeMarkdown -->
          <article v-else-if="reader.contentHtmlSource" class="document-body" v-html="documentHtml" />
          <div v-else class="empty-state">
            {{ reader.content?.hasFile ? '该版本为附件文档，暂不支持正文预览。' : '当前版本暂无可阅读正文。' }}
          </div>
        </div>
        <section v-else-if="canManage" id="knowledge-versions-panel" class="versions-panel reader-tab-enter">
          <p class="muted">编辑会保存为新版本。索引完成后自动发布，旧版本仍可追溯。</p>
          <article v-for="version in reader.detail.versions" :key="version.id" class="version-card">
            <div class="version-card-head">
              <strong>版本 {{ version.versionNo }}</strong
              ><span class="muted">{{ formatDateTime(version.createdAt) }}</span>
            </div>
            <div class="version-badges">
              <UiStatus :map="ingestStatus" :value="version.ingestStatus" /><UiStatus
                :map="publishStatus"
                :value="version.publishStatus"
              /><span>{{ version.chunkCount }} 个片段</span>
            </div>
            <p v-if="version.errorMessage" class="error-state">{{ version.errorMessage }}</p>
            <div class="version-actions">
              <button class="btn small" @click="reader.previewVersion(version.id)">预览正文</button
              ><button
                v-if="version.ingestStatus === 'FAILED' && version.publishStatus !== 'RETIRED'"
                class="btn soft small"
                :disabled="versionMutationId === version.id"
                @click="perform(() => workspace.retryVersion(version.id), '已重新提交索引')"
              >
                重试索引</button
              ><button
                v-if="version.ingestStatus === 'READY' && version.publishStatus !== 'PUBLISHED'"
                class="btn primary small"
                :disabled="versionMutationId === version.id"
                @click="perform(() => workspace.publishVersion(version.id), '版本已发布')"
              >
                发布此版本
              </button>
            </div>
          </article>
          <div class="document-management">
            <button v-if="reader.detail.status === 'PUBLISHED'" class="btn" :disabled="unpublishing" @click="unpublish">
              确认下线</button
            ><button class="btn danger" :disabled="deleting" @click="remove">删除文档</button>
          </div>
        </section>
      </template>
    </UiDrawer>
    <UiModal
      :open="createOpen"
      :busy="creating"
      title="新增知识文档"
      width="720px"
      @close="!creating && (createOpen = false)"
      ><form class="knowledge-form" @submit.prevent="create">
        <div class="form-grid">
          <label class="field"
            >文档标题<input
              v-model="createForm.title"
              class="ui-input"
              maxlength="160"
              required
              placeholder="例如：日常口腔护理操作规范" /></label
          ><label class="field"
            >适用范围<input
              v-model="createForm.description"
              class="ui-input"
              maxlength="500"
              placeholder="简要介绍这份资料" /></label
          ><label class="field"
            >文档分类<select v-model="createForm.category">
              <option v-for="(label, category) in knowledgeCategoryLabels" :key="category" :value="category">
                {{ label }}
              </option>
            </select></label
          >
        </div>
        <label class="field"
          >正文内容<textarea
            v-model="createForm.sourceText"
            rows="12"
            required
            placeholder="粘贴 Markdown 或纯文本正文…"
          />
        </label>
        <p v-if="formError" class="error-state">{{ formError }}</p>
        <div class="modal-actions">
          <button type="button" class="btn" :disabled="creating" @click="createOpen = false">取消</button
          ><button type="submit" class="btn primary" :disabled="creating">
            {{ creating ? '提交中…' : '创建并导入' }}
          </button>
        </div>
      </form></UiModal
    >
    <UiModal
      :open="uploadOpen"
      :busy="uploading"
      title="上传知识文档"
      width="640px"
      @close="!uploading && (uploadOpen = false)"
      ><div class="knowledge-form">
        <label class="field"
          >文档分类<select v-model="uploadCategory">
            <option v-for="(label, category) in knowledgeCategoryLabels" :key="category" :value="category">
              {{ label }}
            </option>
          </select></label
        ><label
          class="upload-zone"
          :class="{ 'is-dragging': dragActive, 'is-busy': uploading }"
          @dragover.prevent="dragActive = !uploading && $event.dataTransfer?.types.includes('Files') === true"
          @dragleave="dragActive = false"
          @drop.prevent="stageFiles($event.dataTransfer?.files)"
          ><UiIcon name="upload" :size="30" /><strong>{{
            dragActive ? '松开以选择文档' : '点击选择或拖入知识文档'
          }}</strong
          ><span>支持 PDF、DOCX（每份最多 20 MiB，PDF 最多 30 页）和 UTF-8 Markdown、TXT（每份最多 512 KiB）</span
          ><input
            type="file"
            accept=".pdf,.docx,.md,.txt"
            multiple
            :disabled="uploading"
            aria-label="选择知识文档"
            @change="selectFiles"
        /></label>
        <div v-for="(file, index) in files" :key="`${index}-${file.name}-${file.lastModified}`" class="upload-file">
          <UiIcon name="file" :size="18" /><span>{{ file.name }}</span
          ><small>{{ (file.size / 1024).toFixed(1) }} KB</small>
          <button
            class="btn small icon-btn"
            type="button"
            :disabled="uploading"
            :aria-label="`移除 ${file.name}`"
            @click="files.splice(index, 1)"
          >
            <UiIcon name="close" :size="14" />
          </button>
          <p v-if="failures.find((item) => item.file === file)" class="error-state">
            {{ failures.find((item) => item.file === file)?.error }}
          </p>
        </div>
        <p v-if="formError" class="error-state">{{ formError }}</p>
        <div class="modal-actions">
          <button class="btn" :disabled="uploading" @click="uploadOpen = false">取消</button
          ><button class="btn primary" :disabled="uploading || !files.length" @click="upload">
            {{ uploading ? '正在上传…' : '上传并建立索引' }}
          </button>
        </div>
      </div></UiModal
    >
    <UiModal
      :open="editOpen"
      :busy="savingEdit"
      title="编辑正文"
      width="850px"
      @close="!savingEdit && (editOpen = false)"
      ><form class="knowledge-form" @submit.prevent="saveEdit">
        <p class="muted">{{ editDraft?.title }} · 本次保存将创建新版本</p>
        <label class="field">文档正文<textarea v-model="editText" rows="19" aria-label="编辑文档正文" /></label>
        <p v-if="formError" class="error-state">{{ formError }}</p>
        <div class="modal-actions">
          <button type="button" class="btn" :disabled="savingEdit" @click="editOpen = false">取消</button
          ><button type="submit" class="btn primary" :disabled="savingEdit">
            {{ savingEdit ? '保存中…' : '保存并更新索引' }}
          </button>
        </div>
      </form></UiModal
    >
  </div>
</template>

<style scoped>
.reader-tab-enter {
  animation: ui-page-in var(--ui-motion-base) var(--ui-ease-out);
}
.knowledge-page {
  gap: 16px;
}
.knowledge-page > .panel {
  padding: 18px;
  border-radius: 16px;
}
.knowledge-overview {
  display: flex;
  align-items: center;
  gap: 24px;
  padding: 18px;
  background: linear-gradient(108deg, #deedf5, #edf3f6 65%, #f7f8f6);
  border-radius: 16px;
  border: 1px solid #ffffffb0;
}
.knowledge-intro {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-right: auto;
}
.library-mark {
  width: 48px;
  height: 48px;
  flex-shrink: 0;
  display: grid;
  place-items: center;
  background: #ffffff9e;
  border-radius: 14px;
  color: var(--ui-muted);
}
.knowledge-intro h2 {
  font-size: 17px;
  margin: 0 0 6px;
  font-weight: 700;
}
.knowledge-intro p {
  font-size: 12px;
  color: var(--ui-muted);
  margin: 0;
}
.knowledge-count {
  display: grid;
  gap: 10px;
  min-width: 60px;
}
.knowledge-count strong {
  font-size: 27px;
  font-weight: 450;
  letter-spacing: -1px;
}
.knowledge-count span {
  font-size: 12px;
  color: var(--ui-muted);
}
.library-controls {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.indexing-note {
  font-size: 12px;
  color: var(--ui-blue);
}
.library-panel {
  padding-bottom: 9px;
}
.library-panel .panel-head h2 {
  display: flex;
  align-items: center;
  gap: 10px;
}
.document-count {
  font-size: 12px;
  background: #edf4fa;
  color: var(--ui-muted);
  padding: 4px 9px;
  border-radius: 20px;
}
.knowledge-search {
  display: flex;
  align-items: center;
  gap: 7px;
  background: #f5f8f9;
  border: 1px solid #e7edef;
  border-radius: 20px;
  padding: 0 12px;
  max-width: 230px;
  color: var(--ui-muted);
}
.knowledge-search input {
  background: none;
  border: 0;
  box-shadow: none;
  padding: 9px 0;
  width: 100%;
  min-width: 0;
  font-size: 12px;
}
.library-panel select {
  font-size: 12px;
  padding: 9px 11px;
}
.filter-summary {
  display: flex;
  justify-content: space-between;
  padding: 9px 5px;
  font-size: 12px;
  color: var(--ui-muted);
}
.filter-summary button {
  border: 0;
  background: none;
  color: var(--ui-blue);
  cursor: pointer;
}
.knowledge-table td {
  padding-top: 14px;
  padding-bottom: 14px;
}
.document-identity {
  display: flex;
  gap: 13px;
  align-items: center;
  max-width: 420px;
}
.document-icon {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 36px;
  height: 40px;
  border-radius: 12px;
  background: #f0f5f9;
  color: var(--ui-muted);
}
.document-title {
  display: block;
  border: 0;
  background: none;
  text-align: left;
  cursor: pointer;
  padding: 0;
  font: inherit;
  font-size: 13px;
  line-height: 1.6;
  color: var(--ui-ink);
  font-weight: 500;
}
.document-title:hover {
  color: var(--ui-blue);
}
.document-version {
  display: block;
  font-size: 12px;
  color: var(--ui-muted);
  margin-top: 6px;
}
.category-label {
  display: inline-block;
  font-size: 12px;
  background: #f4f6f6;
  color: var(--ui-muted);
  padding: 6px 10px;
  border-radius: 20px;
  white-space: nowrap;
}
.ingest-indicator {
  margin-top: 7px;
}
.open-document {
  color: var(--ui-blue);
}
.reader-heading {
  margin-bottom: 16px;
}
.reader-heading h2 {
  font-size: 22px;
  line-height: 1.6;
  margin: 10px 0;
}
.reader-meta {
  display: flex;
  align-items: center;
  gap: 14px;
  font-size: 12px;
  color: var(--ui-muted);
}
.reader-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  border-bottom: 1px solid var(--ui-border);
  padding-bottom: 18px;
  margin-bottom: 16px;
}
.version-selector {
  display: flex;
  align-items: center;
  gap: 13px;
  font-size: 12px;
  color: var(--ui-muted);
  margin: 10px 0 16px;
}
.version-selector select {
  font-size: 12px;
  max-width: 270px;
}
.document-body {
  font-size: 14px;
  line-height: 1.95;
  color: var(--ui-ink);
  overflow-wrap: anywhere;
}
.document-body :deep(h1) {
  font-size: 24px;
}
.document-body :deep(h2) {
  font-size: 20px;
  margin-top: 30px;
}
.document-body :deep(h3) {
  font-size: 16px;
  margin-top: 25px;
}
.document-body :deep(p) {
  margin: 13px 0;
}
.document-body :deep(a) {
  color: var(--ui-blue);
}
.document-body :deep(blockquote) {
  border-left: 3px solid var(--ui-mist);
  padding: 8px 17px;
  margin: 20px 0;
  background: #f5f9fb;
}
.document-body :deep(pre) {
  white-space: pre-wrap;
  background: #f1f5f8;
  border-radius: 12px;
  padding: 17px;
}
.document-body :deep(table) {
  width: 100%;
  border-collapse: collapse;
}
.document-body :deep(th),
.document-body :deep(td) {
  border-bottom: 1px solid var(--ui-border);
  padding: 10px;
  text-align: left;
}
.versions-panel {
  display: grid;
  gap: 14px;
}
.version-card {
  border: 1px solid var(--ui-border);
  padding: 16px;
  border-radius: 16px;
}
.version-card-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 13px;
}
.version-card-head > span {
  font-size: 12px;
}
.version-badges {
  display: flex;
  gap: 9px;
  align-items: center;
  margin: 16px 0;
  font-size: 12px;
  color: var(--ui-muted);
}
.version-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.document-management {
  display: flex;
  justify-content: space-between;
  border-top: 1px solid var(--ui-border);
  padding-top: 16px;
  margin-top: 12px;
}
.knowledge-form {
  display: grid;
  gap: 16px;
}
.modal-actions {
  display: flex;
  gap: 9px;
  justify-content: flex-end;
  margin-top: 5px;
}
.knowledge-form textarea {
  width: 100%;
  resize: vertical;
  line-height: 1.8;
}
.upload-zone {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 15px;
  padding: 18px;
  border: 1px dashed #b6ccde;
  border-radius: 16px;
  background: #f0f6fa;
  color: var(--ui-muted);
  cursor: pointer;
  text-align: center;
}
.upload-zone {
  transition:
    border-color var(--ui-motion-fast),
    box-shadow var(--ui-motion-fast),
    background-color var(--ui-motion-fast);
}
.upload-zone > * {
  pointer-events: none;
}
.upload-zone:not(.is-busy):is(:hover, :focus-within, .is-dragging) {
  border-color: var(--ui-blue);
  box-shadow: 0 0 0 3px #88a8d928;
}
.upload-zone.is-dragging {
  background: #e2eef7;
  border-style: solid;
}
.upload-zone.is-busy {
  cursor: wait;
}
.upload-zone svg {
  color: var(--ui-blue);
  transition: transform var(--ui-motion-base) var(--ui-ease-out);
}
@media (prefers-reduced-motion: no-preference) {
  .upload-zone:not(.is-busy):hover svg {
    transform: translateY(-3px);
  }
  .upload-zone.is-dragging svg {
    transform: translateY(3px);
  }
}
.upload-zone strong {
  font-size: 14px;
  font-weight: 500;
  color: var(--ui-ink);
}
.upload-zone span {
  font-size: 12px;
  line-height: 1.8;
}
.upload-zone input {
  position: absolute;
  width: 1px;
  min-height: 0;
  height: 1px;
  padding: 0;
  opacity: 0;
}
.upload-file > span {
  min-width: 0;
  overflow-wrap: anywhere;
}
.upload-file {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding: 12px 15px;
  border: 1px solid var(--ui-border);
  border-radius: 12px;
  font-size: 12px;
}
.upload-file small {
  margin-left: auto;
  color: var(--ui-muted);
}
.upload-file p {
  flex-basis: 100%;
  margin: 3px 0 0;
}
.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
}
@media (max-width: 1150px) {
  .knowledge-overview {
    gap: 18px;
    padding: 18px;
  }
  .knowledge-intro {
    gap: 13px;
  }
  .knowledge-intro h2 {
    font-size: 18px;
  }
  .knowledge-intro p {
    max-width: 220px;
    line-height: 1.7;
  }
  .library-mark {
    width: 48px;
    height: 48px;
  }
  .knowledge-count strong {
    font-size: 27px;
  }
  .library-panel .panel-head {
    align-items: flex-start;
    gap: 16px;
  }
  .knowledge-search {
    max-width: 180px;
  }
}
@media (max-width: 760px) {
  .knowledge-overview {
    flex-wrap: wrap;
    gap: 16px;
  }
  .knowledge-intro {
    width: 100%;
  }
  .knowledge-count {
    flex: 1;
  }
  .library-controls {
    overflow: auto;
  }
  .indexing-note {
    display: none;
  }
  .library-panel .panel-head {
    flex-direction: column;
  }
  .library-panel .toolbar {
    flex-wrap: wrap;
  }
  .knowledge-table {
    min-width: 720px;
  }
  .reader-toolbar {
    flex-wrap: wrap;
  }
}
</style>

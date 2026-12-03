<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import ZyIcon from '@/shared/components/ZyIcon.vue'
import { knowledgeApi, type DocumentListItem, type KnowledgeDocument } from '../api/knowledge'

const auth = useAuthStore()
const documents = ref<DocumentListItem[]>([])
const detail = ref<KnowledgeDocument | null>(null)
const detailVisible = ref(false)
const loading = ref(false)

const createVisible = ref(false)
const createForm = reactive({ title: '', description: '', category: 'SOP', sourceText: '' })
const creating = ref(false)

const statusLabel: Record<string, string> = {
  DRAFT: '草稿', PUBLISHED: '已发布', UNPUBLISHED: '已下线'
}
const ingestLabel: Record<string, string> = {
  PENDING: '待导入', RUNNING: '导入中', READY: '已索引', FAILED: '导入失败'
}
const publishLabel: Record<string, string> = {
  UNPUBLISHED: '未发布', PUBLISHED: '已发布', RETIRED: '已下线'
}
const categoryLabel: Record<string, string> = {
  SOP: '护理规范', REGULATION: '规章制度', TRAINING: '培训资料'
}

async function load() {
  loading.value = true
  try {
    documents.value = await knowledgeApi.list()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '知识库加载失败')
  } finally {
    loading.value = false
  }
}

async function openDetail(row: DocumentListItem) {
  try {
    detail.value = await knowledgeApi.get(row.id)
    detailVisible.value = true
  } catch (e: any) {
    ElMessage.error(e?.message ?? '详情加载失败')
  }
}

async function submitCreate() {
  if (!createForm.title.trim() || !createForm.sourceText.trim()) {
    ElMessage.warning('请填写标题与正文')
    return
  }
  creating.value = true
  try {
    const { id } = await knowledgeApi.create({
      title: createForm.title.trim(),
      description: createForm.description || undefined,
      category: createForm.category
    })
    await knowledgeApi.createVersion(id, { sourceText: createForm.sourceText })
    ElMessage.success('已提交导入，稍候刷新查看索引状态')
    createVisible.value = false
    createForm.title = ''
    createForm.description = ''
    createForm.sourceText = ''
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '创建失败')
  } finally {
    creating.value = false
  }
}

async function publish(versionId: number) {
  try {
    await knowledgeApi.publish(versionId)
    ElMessage.success('已发布，问答将使用该版本')
    await load()
    if (detail.value) detail.value = await knowledgeApi.get(detail.value.id)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '发布失败')
  }
}

async function unpublish(id: number) {
  try {
    await ElMessageBox.confirm('下线后问答将不再检索该文档，确认继续？', '下线文档')
  } catch {
    return
  }
  try {
    await knowledgeApi.unpublish(id)
    ElMessage.success('已下线，检索不再返回该文档')
    await load()
    if (detail.value) detail.value = await knowledgeApi.get(detail.value.id)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '下线失败')
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">护理知识库</h2>
        <div class="page-sub">只有「已发布」的版本会被问答检索；导入完成但未发布的内容不会被引用</div>
      </div>
      <div class="head-actions">
        <el-button :loading="loading" @click="load">
          <ZyIcon name="refresh" :size="15" style="margin-right: 6px" />刷新
        </el-button>
        <el-button v-if="auth.can('knowledge:manage')" type="primary" @click="createVisible = true">
          <ZyIcon name="plus" :size="15" style="margin-right: 6px" />新增文档
        </el-button>
      </div>
    </div>

    <div class="panel table-panel">
      <el-table :data="documents" v-loading="loading" @row-click="openDetail">
        <el-table-column label="文档" min-width="260">
          <template #default="{ row }">
            <div class="doc-cell">
              <span class="doc-icon"><ZyIcon name="book" :size="16" /></span>
              <div class="doc-text">
                <span class="doc-title">{{ row.title }}</span>
                <span class="doc-sub">{{ row.chunkCount }} 个检索片段</span>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="类别" width="112">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ categoryLabel[row.category] ?? row.category }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="102">
          <template #default="{ row }">
            <span class="state" :class="row.status === 'PUBLISHED' ? 'on' : 'off'">
              {{ statusLabel[row.status] ?? row.status }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="版本" width="80">
          <template #default="{ row }">
            <span class="version-pill">{{ row.activeVersionNo ? 'v' + row.activeVersionNo : '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="updatedAt" label="更新时间" width="170">
          <template #default="{ row }"><span class="muted">{{ row.updatedAt?.replace('T', ' ') }}</span></template>
        </el-table-column>
      </el-table>
    </div>

    <el-drawer v-model="detailVisible" title="文档版本" size="540px">
      <template v-if="detail">
        <div class="detail-title">{{ detail.title }}</div>
        <div class="detail-sub">{{ detail.description || '无描述' }}</div>
        <div class="versions">
          <div v-for="v in detail.versions" :key="v.id" class="version">
            <div class="version-head">
              <span class="version-name">第 {{ v.versionNo }} 版</span>
              <el-tag size="small" :type="v.ingestStatus === 'READY' ? 'success' : v.ingestStatus === 'FAILED' ? 'danger' : 'info'">
                {{ ingestLabel[v.ingestStatus] }}
              </el-tag>
              <el-tag size="small" :type="v.publishStatus === 'PUBLISHED' ? 'success' : 'info'">
                {{ publishLabel[v.publishStatus] }}
              </el-tag>
            </div>
            <div class="version-meta">{{ v.chunkCount }} 个片段 · {{ v.embeddingModel || '—' }}</div>
            <div v-if="v.errorMessage" class="version-error">{{ v.errorMessage }}</div>
            <div class="version-actions">
              <el-button v-if="v.ingestStatus === 'READY' && v.publishStatus !== 'PUBLISHED'"
                         size="small" type="primary" @click="publish(v.id)">发布此版本</el-button>
            </div>
          </div>
        </div>
        <el-button v-if="detail.status === 'PUBLISHED'" size="small" type="danger" plain
                   @click="unpublish(detail.id)">下线整个文档</el-button>
      </template>
    </el-drawer>

    <el-dialog v-model="createVisible" title="新增知识文档" width="680px">
      <el-form label-width="80px">
        <el-form-item label="标题">
          <el-input v-model="createForm.title" maxlength="200" placeholder="如 协助沐浴操作规范" />
        </el-form-item>
        <el-form-item label="类别">
          <el-select v-model="createForm.category" style="width: 200px">
            <el-option label="护理规范" value="SOP" />
            <el-option label="规章制度" value="REGULATION" />
            <el-option label="培训资料" value="TRAINING" />
          </el-select>
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="createForm.description" maxlength="500" />
        </el-form-item>
        <el-form-item label="正文">
          <el-input v-model="createForm.sourceText" type="textarea" :rows="12"
                    placeholder="支持 Markdown；用 ## 分节，检索时会按节返回引用位置" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="submitCreate">创建并导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.head-actions { display: flex; gap: 8px; }
.table-panel { padding: 6px 20px 4px; }

.doc-cell { display: flex; align-items: center; gap: 11px; }
.doc-icon {
  width: 34px; height: 34px; border-radius: 12px; flex: none;
  display: grid; place-items: center;
  background: var(--zyyh-sky-soft); color: var(--zyyh-sky-ink);
}
.doc-text { display: flex; flex-direction: column; line-height: 1.3; }
.doc-title { font-weight: 600; color: var(--zyyh-ink); }
.doc-sub { font-size: 11.5px; color: var(--zyyh-muted); }

.state { display: inline-flex; align-items: center; gap: 6px; font-size: 12.5px; }
.state::before { content: ''; width: 6px; height: 6px; border-radius: 50%; background: var(--zyyh-faint); }
.state.on::before { background: #3d9c78; box-shadow: 0 0 0 3px rgba(61, 156, 120, .14); }

.version-pill {
  font-size: 11.5px; font-weight: 600; color: var(--zyyh-ink-2);
  background: var(--zyyh-bg-2); border-radius: 7px; padding: 2px 8px;
}
.muted { color: var(--zyyh-muted); font-size: 12px; font-variant-numeric: tabular-nums; }

.detail-title { font-weight: 650; font-size: 17px; letter-spacing: -.01em; }
.detail-sub { color: var(--zyyh-muted); font-size: 12.5px; margin-top: 5px; }
.versions { margin-top: 18px; display: grid; gap: 10px; }
.version { border-radius: 16px; background: var(--zyyh-bg-2); padding: 13px 15px; }
.version-head { display: flex; gap: 8px; align-items: center; font-size: 13px; }
.version-name { font-weight: 600; }
.version-meta { color: var(--zyyh-muted); font-size: 11.5px; margin-top: 6px; }
.version-error { color: var(--zyyh-danger); font-size: 12px; margin-top: 6px; }
.version-actions { margin-top: 10px; }
:deep(.el-table__row) { cursor: pointer; }
</style>

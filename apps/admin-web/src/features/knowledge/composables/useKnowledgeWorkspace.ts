import { computed, onMounted, onScopeDispose, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { knowledgeApi } from '../api/knowledge'
import { isKnowledgeIndexing, useKnowledgeLibrary } from './useKnowledgeLibrary'
import { useKnowledgeReader, type KnowledgeReaderTarget } from './useKnowledgeReader'

interface KnowledgeCreateInput {
  title: string
  description?: string
  category?: string
  sourceText?: string
}

export interface KnowledgeEditDraft {
  documentId: number
  title: string
  description: string
  category: string
  baseVersionId: number
  sourceText: string
}

export interface KnowledgeUploadFailure {
  file: File
  error: string
}

/** 组合目录、阅读和变更流程，供净室页面复用而不绑定任何组件库。 */
export function useKnowledgeWorkspace() {
  const auth = useAuthStore()
  const canManage = computed(() => auth.can('knowledge:manage'))
  const canRead = computed(() => auth.can('knowledge:read') || canManage.value)
  const library = useKnowledgeLibrary()
  const reader = useKnowledgeReader(canManage)

  const creating = ref(false)
  const uploading = ref(false)
  const preparingEdit = ref(false)
  const savingEdit = ref(false)
  const deleting = ref(false)
  const unpublishing = ref(false)
  const versionMutationId = ref<number>()

  function requireManage(): void {
    if (!canManage.value) throw new Error('当前账号没有知识库管理权限')
  }

  function requireTarget(documentId?: number): KnowledgeReaderTarget {
    const target = reader.currentTarget()
    if (!target || (documentId !== undefined && target.documentId !== documentId)) {
      throw new Error('文档阅读窗口已关闭，请重新打开后再操作')
    }
    return target
  }

  async function createDocument(input: KnowledgeCreateInput): Promise<void> {
    requireManage()
    creating.value = true
    try {
      await knowledgeApi.create(input)
      await library.load()
    } finally {
      creating.value = false
    }
  }

  async function uploadDocuments(
    files: File[],
    category: string
  ): Promise<{ accepted: number; failures: KnowledgeUploadFailure[] }> {
    requireManage()
    uploading.value = true
    const failures: KnowledgeUploadFailure[] = []
    let accepted = 0
    try {
      for (const file of files) {
        try {
          if (!/\.(pdf|docx|md|txt)$/i.test(file.name)) throw new Error('请选择 PDF、DOCX、Markdown 或 TXT 文档')
          const binary = /\.(pdf|docx)$/i.test(file.name)
          if (!file.size) throw new Error('文件内容为空')
          if (file.size > (binary ? 20 * 1024 * 1024 : 512 * 1024))
            throw new Error(binary ? '文件超过 20 MiB' : '文本超过 512 KiB')
          await knowledgeApi.upload(file, category)
          accepted++
        } catch (reason: any) {
          failures.push({ file, error: reason?.message ?? '上传失败' })
        }
      }
      await library.load()
      return { accepted, failures }
    } finally {
      uploading.value = false
    }
  }

  async function prepareEdit(): Promise<KnowledgeEditDraft | null> {
    requireManage()
    const document = reader.detail.value
    const target = requireTarget(document?.id)
    preparingEdit.value = true
    try {
      const latest = document!.versions[0]
      const latestContent = latest ? await knowledgeApi.content(latest.id) : null
      if (!reader.isCurrent(target)) return null
      return {
        documentId: document!.id,
        title: document!.title,
        description: document!.description ?? '',
        category: document!.category,
        baseVersionId: latest?.id ?? 0,
        sourceText: latestContent?.sourceText ?? ''
      }
    } finally {
      preparingEdit.value = false
    }
  }

  async function saveEdit(draft: KnowledgeEditDraft, sourceText: string): Promise<void> {
    requireManage()
    const target = requireTarget(draft.documentId)
    savingEdit.value = true
    try {
      const { id } = await knowledgeApi.createVersion(draft.documentId, {
        sourceText,
        baseVersionId: draft.baseVersionId,
        autoPublish: true
      })
      await reader.refreshAfterMutation(target, id)
      if (reader.isCurrent(target)) reader.activeTab.value = 'versions'
      await library.load()
    } finally {
      savingEdit.value = false
    }
  }

  async function retryVersion(versionId: number): Promise<void> {
    requireManage()
    const target = requireTarget()
    versionMutationId.value = versionId
    try {
      await knowledgeApi.retry(versionId)
      await reader.refreshAfterMutation(target)
      await library.load()
    } finally {
      versionMutationId.value = undefined
    }
  }

  async function publishVersion(versionId: number): Promise<void> {
    requireManage()
    const target = requireTarget()
    versionMutationId.value = versionId
    try {
      await knowledgeApi.publish(versionId)
      await reader.refreshAfterMutation(target)
      await library.load()
    } finally {
      versionMutationId.value = undefined
    }
  }

  async function unpublishDocument(documentId: number): Promise<void> {
    requireManage()
    const target = requireTarget(documentId)
    unpublishing.value = true
    try {
      await knowledgeApi.unpublish(documentId)
      await reader.refreshAfterMutation(target)
      await library.load()
    } finally {
      unpublishing.value = false
    }
  }

  async function deleteDocument(documentId: number): Promise<void> {
    requireManage()
    requireTarget(documentId)
    deleting.value = true
    try {
      await knowledgeApi.remove(documentId)
      reader.closeDetail(documentId)
      await library.load()
    } finally {
      deleting.value = false
    }
  }

  let refreshTimer: number | undefined
  let checkingIndex = false
  onMounted(() => {
    if (!canRead.value) return
    void library.load()
    refreshTimer = window.setInterval(async () => {
      if (checkingIndex || library.loading.value || !canManage.value) return
      const open = reader.detail.value
      const hasPendingDetail = open?.versions.some(
        (version) => version.publishStatus !== 'RETIRED' && isKnowledgeIndexing(version.ingestStatus)
      )
      if (!hasPendingDetail && !library.hasIndexingDocuments.value) return
      checkingIndex = true
      const target = reader.currentTarget()
      try {
        await library.load(true)
        if (open && hasPendingDetail && target && reader.isCurrent(target) && target.documentId === open.id) {
          await reader.refreshForPolling()
        }
      } finally {
        checkingIndex = false
      }
    }, 2500)
  })

  onScopeDispose(() => {
    if (refreshTimer !== undefined) window.clearInterval(refreshTimer)
  })

  return {
    canRead,
    canManage,
    library,
    reader,
    creating,
    uploading,
    preparingEdit,
    savingEdit,
    deleting,
    unpublishing,
    versionMutationId,
    createDocument,
    uploadDocuments,
    prepareEdit,
    saveEdit,
    retryVersion,
    publishVersion,
    unpublishDocument,
    deleteDocument
  }
}

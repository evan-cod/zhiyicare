import { computed, onScopeDispose, ref, type ComputedRef } from 'vue'
import { knowledgeApi, type DocumentListItem, type KnowledgeContent, type KnowledgeDocument } from '../api/knowledge'

export interface KnowledgeReaderTarget {
  documentId: number
  generation: number
}

/**
 * 阅读抽屉的详情、版本和正文状态。详情代次与正文代次分开失效，
 * 避免切换文档、切换版本或关闭抽屉后落地过期响应。
 */
export function useKnowledgeReader(canManage: ComputedRef<boolean>) {
  const detailVisible = ref(false)
  const detail = ref<KnowledgeDocument | null>(null)
  const detailLoading = ref(false)
  const detailError = ref('')
  const content = ref<KnowledgeContent | null>(null)
  const contentLoading = ref(false)
  const contentError = ref('')
  const selectedVersionId = ref<number>()
  const activeTab = ref<'content' | 'versions'>('content')
  let detailGeneration = 0
  let contentGeneration = 0

  const contentHtmlSource = computed(() => content.value?.sourceText ?? '')
  const wordCount = computed(() => contentHtmlSource.value.replace(/\s/g, '').length)

  function isCurrent(target: KnowledgeReaderTarget): boolean {
    return target.generation === detailGeneration && detailVisible.value && detail.value?.id === target.documentId
  }

  function currentTarget(): KnowledgeReaderTarget | null {
    const documentId = detail.value?.id
    return detailVisible.value && documentId !== undefined ? { documentId, generation: detailGeneration } : null
  }

  async function loadContent(versionId?: number): Promise<void> {
    if (versionId !== undefined && detail.value && !canManage.value && versionId !== detail.value.activeVersionId) {
      return
    }
    const generation = ++contentGeneration
    const ownerGeneration = detailGeneration
    const documentId = detail.value?.id
    selectedVersionId.value = versionId
    content.value = null
    contentError.value = ''
    contentLoading.value = versionId !== undefined
    if (versionId === undefined) return
    try {
      const result = await knowledgeApi.content(versionId)
      if (
        generation === contentGeneration &&
        ownerGeneration === detailGeneration &&
        detailVisible.value &&
        detail.value?.id === documentId
      ) {
        content.value = result
      }
    } catch (reason: any) {
      if (
        generation === contentGeneration &&
        ownerGeneration === detailGeneration &&
        detailVisible.value &&
        detail.value?.id === documentId
      ) {
        contentError.value = reason?.message ?? '正文加载失败'
      }
    } finally {
      if (generation === contentGeneration && ownerGeneration === detailGeneration) {
        contentLoading.value = false
      }
    }
  }

  async function openDetail(row: Pick<DocumentListItem, 'id'>): Promise<void> {
    const generation = ++detailGeneration
    contentGeneration++
    detailVisible.value = true
    detail.value = null
    detailLoading.value = true
    detailError.value = ''
    content.value = null
    contentLoading.value = false
    contentError.value = ''
    selectedVersionId.value = undefined
    activeTab.value = 'content'
    try {
      const result = await knowledgeApi.get(row.id)
      if (generation !== detailGeneration || !detailVisible.value) return
      detail.value = result
      const initialVersion = result.activeVersionId ?? (canManage.value ? result.versions[0]?.id : undefined)
      await loadContent(initialVersion)
    } catch (reason: any) {
      if (generation === detailGeneration && detailVisible.value) {
        detailError.value = reason?.message ?? '详情加载失败'
      }
    } finally {
      if (generation === detailGeneration) detailLoading.value = false
    }
  }

  function closeDetail(documentId?: number): void {
    if (documentId !== undefined && detail.value?.id !== documentId) return
    detailGeneration++
    contentGeneration++
    detailVisible.value = false
    detailLoading.value = false
    detail.value = null
    detailError.value = ''
    content.value = null
    contentLoading.value = false
    contentError.value = ''
    selectedVersionId.value = undefined
    activeTab.value = 'content'
  }

  function previewVersion(versionId: number): void {
    activeTab.value = 'content'
    void loadContent(versionId)
  }

  /** 变更后的刷新沿用打开时的代次；期间换文档或关闭都不会刷新新上下文。 */
  async function refreshAfterMutation(target: KnowledgeReaderTarget, preferredVersionId?: number): Promise<void> {
    if (!isCurrent(target)) return
    try {
      const result = await knowledgeApi.get(target.documentId)
      if (!isCurrent(target)) return
      const versionId = preferredVersionId ?? selectedVersionId.value
      detail.value = result
      detailError.value = ''
      await loadContent(versionId)
    } catch (reason: any) {
      if (isCurrent(target)) detailError.value = reason?.message ?? '详情刷新失败'
    }
  }

  /** 索引轮询仅在当前版本自动切换或发布状态改变时重取正文。 */
  async function refreshForPolling(): Promise<void> {
    const target = currentTarget()
    const previous = detail.value
    if (!target || !previous) return
    const previousActiveVersionId = previous.activeVersionId
    const previousSelectedVersionId = selectedVersionId.value
    const previousPublishStatus = content.value?.publishStatus
    try {
      const updated = await knowledgeApi.get(target.documentId)
      if (!isCurrent(target)) return
      detail.value = updated
      detailError.value = ''
      if (
        previousSelectedVersionId === previousActiveVersionId &&
        updated.activeVersionId !== previousActiveVersionId
      ) {
        await loadContent(updated.activeVersionId ?? undefined)
      } else {
        const selectedStatus = updated.versions.find(
          (version) => version.id === previousSelectedVersionId
        )?.publishStatus
        if (previousPublishStatus !== selectedStatus) {
          await loadContent(previousSelectedVersionId)
        }
      }
    } catch {
      // 后台轮询短暂失败时保留当前正文，下一次轮询继续。
    }
  }

  onScopeDispose(() => {
    detailGeneration++
    contentGeneration++
  })

  return {
    detailVisible,
    detail,
    detailLoading,
    detailError,
    content,
    contentLoading,
    contentError,
    selectedVersionId,
    activeTab,
    contentHtmlSource,
    wordCount,
    isCurrent,
    currentTarget,
    loadContent,
    openDetail,
    closeDetail,
    previewVersion,
    refreshAfterMutation,
    refreshForPolling
  }
}

import { computed, onScopeDispose, ref } from 'vue'
import { knowledgeApi, type DocumentListItem } from '../api/knowledge'

export const knowledgeCategoryLabels: Record<string, string> = {
  SOP: '护理规范',
  REGULATION: '规章制度',
  TRAINING: '培训资料'
}

/** 只筛选已经取得的目录，不为了本地搜索额外请求服务端。 */
export function filterKnowledgeDocuments(
  documents: DocumentListItem[],
  query: string,
  category: string,
  status: string
): DocumentListItem[] {
  const keyword = query.trim().toLocaleLowerCase()
  return documents.filter((document) => {
    const categoryText = `${knowledgeCategoryLabels[document.category] ?? ''} ${document.category}`.toLocaleLowerCase()
    const matchesQuery =
      !keyword || document.title.toLocaleLowerCase().includes(keyword) || categoryText.includes(keyword)
    return (
      matchesQuery &&
      (category === 'ALL' || document.category === category) &&
      (status === 'ALL' || document.status === status)
    )
  })
}

export function isKnowledgeIndexing(status?: string): boolean {
  return status === 'PENDING' || status === 'RUNNING'
}

/** 文档目录与本地筛选。请求序号同时防止手动刷新和后台轮询互相覆盖。 */
export function useKnowledgeLibrary() {
  const documents = ref<DocumentListItem[]>([])
  const query = ref('')
  const categoryFilter = ref('ALL')
  const statusFilter = ref('ALL')
  const loading = ref(false)
  const error = ref('')
  let listGeneration = 0

  const filteredDocuments = computed(() =>
    filterKnowledgeDocuments(documents.value, query.value, categoryFilter.value, statusFilter.value)
  )
  const hasFilters = computed(
    () => Boolean(query.value.trim()) || categoryFilter.value !== 'ALL' || statusFilter.value !== 'ALL'
  )
  const publishedCount = computed(() => documents.value.filter((document) => document.status === 'PUBLISHED').length)
  const indexingCount = computed(
    () => documents.value.filter((document) => isKnowledgeIndexing(document.latestIngestStatus)).length
  )
  const hasIndexingDocuments = computed(() => indexingCount.value > 0)

  function resetFilters() {
    query.value = ''
    categoryFilter.value = 'ALL'
    statusFilter.value = 'ALL'
  }

  async function load(quiet = false): Promise<void> {
    const generation = ++listGeneration
    if (!quiet) {
      loading.value = true
      error.value = ''
    }
    try {
      const result = await knowledgeApi.list()
      if (generation === listGeneration) documents.value = result
    } catch (reason: any) {
      if (generation === listGeneration && !quiet) {
        error.value = reason?.message ?? '知识库加载失败'
      }
    } finally {
      if (generation === listGeneration && !quiet) loading.value = false
    }
  }

  onScopeDispose(() => {
    listGeneration++
  })

  return {
    documents,
    query,
    categoryFilter,
    statusFilter,
    loading,
    error,
    filteredDocuments,
    hasFilters,
    publishedCount,
    indexingCount,
    hasIndexingDocuments,
    resetFilters,
    load
  }
}

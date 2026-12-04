import { http } from '@/shared/api/http'

export interface KnowledgeVersion {
  id: number
  versionNo: number
  ingestStatus: 'PENDING' | 'RUNNING' | 'READY' | 'FAILED'
  publishStatus: 'UNPUBLISHED' | 'PUBLISHED' | 'RETIRED'
  chunkCount: number
  embeddingModel?: string
  errorMessage?: string
  createdAt?: string
  publishedAt?: string
  hasFile: boolean
}

export interface KnowledgeDocument {
  id: number
  title: string
  description?: string
  category: string
  status: 'DRAFT' | 'PUBLISHED' | 'UNPUBLISHED'
  activeVersionId?: number | null
  activeVersion?: { id: number; versionNo: number; chunkCount: number; publishedAt?: string } | null
  versions: KnowledgeVersion[]
  updatedAt?: string
}

export interface DocumentListItem {
  id: number
  title: string
  category: string
  status: string
  latestIngestStatus?: KnowledgeVersion['ingestStatus']
  activeVersionNo?: number | null
  chunkCount: number
  updatedAt?: string
}

export interface KnowledgeContent {
  documentId: number
  versionId: number
  versionNo: number
  title: string
  publishStatus: 'UNPUBLISHED' | 'PUBLISHED' | 'RETIRED'
  sourceText: string | null
  hasFile: boolean
}

export const knowledgeApi = {
  content: (id: number) => http.get<KnowledgeContent>(`/knowledge/versions/${id}/content`),
  list: () => http.get<DocumentListItem[]>('/knowledge/documents'),
  get: (id: number) => http.get<KnowledgeDocument>(`/knowledge/documents/${id}`),
  create: (body: { title: string; description?: string; category?: string; sourceText?: string }) =>
    http.post<{ id: number }>('/knowledge/documents', body),
  upload: (file: File, category: string) => {
    const form = new FormData()
    form.append('file', file)
    form.append('category', category)
    return http.upload<{ id: number; versionId: number }>('/knowledge/documents/upload', form)
  },
  createVersion: (id: number, body: { sourceText: string; autoPublish?: boolean; baseVersionId?: number }) =>
    http.post<{ id: number }>(`/knowledge/documents/${id}/versions`, body),
  retry: (versionId: number) => http.post(`/knowledge/versions/${versionId}/retry`),
  remove: (id: number) => http.del(`/knowledge/documents/${id}`),
  publish: (versionId: number) => http.post(`/knowledge/versions/${versionId}/publish`),
  unpublish: (id: number) => http.post(`/knowledge/documents/${id}/unpublish`)
}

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
  activeVersionNo?: number | null
  chunkCount: number
  updatedAt?: string
}

export const knowledgeApi = {
  list: () => http.get<DocumentListItem[]>('/knowledge/documents'),
  get: (id: number) => http.get<KnowledgeDocument>(`/knowledge/documents/${id}`),
  create: (body: { title: string; description?: string; category?: string }) =>
    http.post<{ id: number }>('/knowledge/documents', body),
  createVersion: (id: number, body: { sourceText?: string; fileId?: number }) =>
    http.post<{ id: number }>(`/knowledge/documents/${id}/versions`, body),
  publish: (versionId: number) => http.post(`/knowledge/versions/${versionId}/publish`),
  unpublish: (id: number) => http.post(`/knowledge/documents/${id}/unpublish`)
}

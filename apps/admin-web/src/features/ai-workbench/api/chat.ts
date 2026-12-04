import { http } from '@/shared/api/http'

export interface Conversation {
  id: number
  title: string
  messageCount: number
  updatedAt?: string
}
export interface AssistantProfile {
  name: string
  description: string
  model: string
}
export interface Citation {
  documentId: number
  documentTitle: string
  documentVersion: number
  section: string
  chunkId: string
  snippet: string
  sourceIndex?: number
}
export interface Message {
  messageId: string
  role: 'user' | 'assistant'
  content: string
  citations: Citation[]
  answerSource?: 'DOCUMENT' | 'GENERAL' | 'BUSINESS' | 'UNAVAILABLE' | 'REFUSAL' | 'ASSISTANT' | null
  retrievalStatus?: 'MATCHED' | 'EMPTY' | 'UNAVAILABLE' | 'NOT_REQUESTED' | null
  warnings?: string[]
  createdAt?: string
}

export const chatApi = {
  assistant: () => http.get<AssistantProfile>('/ai/conversations/assistant'),
  list: () => http.get<Conversation[]>('/ai/conversations'),
  create: (title?: string) => http.post<{ id: number }>('/ai/conversations', { title }),
  messages: (id: number) => http.get<Message[]>(`/ai/conversations/${id}/messages`),
  remove: (id: number) => http.del(`/ai/conversations/${id}`)
}

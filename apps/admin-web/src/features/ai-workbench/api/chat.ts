import { http } from '@/shared/api/http'

export interface Conversation { id: number; title: string; messageCount: number; updatedAt?: string }
export interface Citation {
  documentId: number
  documentTitle: string
  documentVersion: number
  section: string
  chunkId: string
  snippet: string
}
export interface Message {
  messageId: string
  role: 'user' | 'assistant'
  content: string
  citations: Citation[]
  createdAt?: string
}

export const chatApi = {
  list: () => http.get<Conversation[]>('/ai/conversations'),
  create: (title?: string) => http.post<{ id: number }>('/ai/conversations', { title }),
  messages: (id: number) => http.get<Message[]>(`/ai/conversations/${id}/messages`),
  remove: (id: number) => http.del(`/ai/conversations/${id}`)
}

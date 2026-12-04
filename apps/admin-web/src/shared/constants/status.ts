/**
 * 浏览器侧状态语义集中定义：文案与色调只在这里维护一份。
 * 页面里禁止再各自写 Record<string, string> 的中文映射。
 */

export type Tone = 'jade' | 'amber' | 'coral' | 'iris' | 'cyan' | 'neutral'

export interface StatusMeta {
  label: string
  tone: Tone
}

const meta = (label: string, tone: Tone): StatusMeta => ({ label, tone })

export const taskStatus: Record<string, StatusMeta> = {
  PENDING: meta('待执行', 'iris'),
  IN_PROGRESS: meta('执行中', 'amber'),
  COMPLETED: meta('已完成', 'jade'),
  CANCELLED: meta('已取消', 'neutral')
}

export const executionStatus: Record<string, StatusMeta> = {
  DRAFT: meta('草稿', 'neutral'),
  SUBMITTING: meta('提交中', 'amber'),
  QUEUED: meta('排队中', 'amber'),
  RUNNING: meta('分析中', 'amber'),
  SUCCEEDED: meta('已分析', 'jade'),
  FAILED: meta('分析失败', 'coral'),
  NEEDS_INPUT: meta('待补充输入', 'coral'),
  CANCELLED: meta('已取消', 'neutral')
}

export const reviewStatus: Record<string, StatusMeta> = {
  NOT_READY: meta('不可审核', 'neutral'),
  PENDING: meta('待审核', 'amber'),
  NEEDS_MORE_INPUT: meta('要求补充', 'amber'),
  CONFIRMED: meta('已确认', 'jade'),
  REJECTED: meta('已驳回', 'coral')
}

export const reviewDecision: Record<string, StatusMeta> = {
  CONFIRMED: meta('确认', 'jade'),
  REJECTED: meta('驳回', 'coral'),
  NEEDS_MORE_INPUT: meta('要求补充', 'amber')
}

export const residentStatus: Record<string, StatusMeta> = {
  ACTIVE: meta('在册', 'jade'),
  LEFT: meta('已离院', 'neutral'),
  ARCHIVED: meta('已归档', 'neutral')
}

export const careLevel: Record<string, StatusMeta> = {
  HIGH: meta('高护理', 'coral'),
  MEDIUM: meta('中护理', 'amber'),
  LOW: meta('低护理', 'jade')
}

export const planStatus: Record<string, StatusMeta> = {
  DRAFT: meta('草稿', 'neutral'),
  ACTIVE: meta('已发布', 'jade'),
  ARCHIVED: meta('已归档', 'amber')
}

export const documentStatus: Record<string, StatusMeta> = {
  DRAFT: meta('草稿', 'amber'),
  PUBLISHED: meta('已发布', 'jade'),
  UNPUBLISHED: meta('已下线', 'neutral')
}

export const ingestStatus: Record<string, StatusMeta> = {
  PENDING: meta('待导入', 'neutral'),
  RUNNING: meta('导入中', 'amber'),
  READY: meta('已索引', 'jade'),
  FAILED: meta('导入失败', 'coral')
}

export const publishStatus: Record<string, StatusMeta> = {
  UNPUBLISHED: meta('未发布', 'amber'),
  PUBLISHED: meta('已发布', 'jade'),
  RETIRED: meta('已下线', 'neutral')
}

/** 查表兜底：未知状态原样显示，避免把后端新枚举吞成「未知」。 */
export function statusOf(table: Record<string, StatusMeta>, key?: string | null): StatusMeta {
  if (!key) return meta('—', 'neutral')
  return table[key] ?? meta(key, 'neutral')
}

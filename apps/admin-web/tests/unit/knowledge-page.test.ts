/* eslint-disable vue/one-component-per-file -- lightweight Ui overlay stubs */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import KnowledgeView from '../../src/ui/pages/knowledge/KnowledgeView.vue'
import {
  knowledgeApi,
  type DocumentListItem,
  type KnowledgeContent,
  type KnowledgeDocument
} from '../../src/features/knowledge/api/knowledge'
import { filterKnowledgeDocuments } from '../../src/features/knowledge/composables/useKnowledgeLibrary'
import { documentStatus, ingestStatus, publishStatus, statusOf } from '../../src/shared/constants/status'

const toast = vi.hoisted(() => ({ success: vi.fn(), error: vi.fn(), warning: vi.fn(), info: vi.fn() }))
const access = vi.hoisted(() => ({ read: true, manage: true }))

vi.mock('../../src/features/knowledge/api/knowledge', () => ({
  knowledgeApi: {
    list: vi.fn(),
    get: vi.fn(),
    content: vi.fn(),
    create: vi.fn(),
    upload: vi.fn(),
    createVersion: vi.fn(),
    retry: vi.fn(),
    remove: vi.fn(),
    publish: vi.fn(),
    unpublish: vi.fn()
  }
}))

vi.mock('../../src/stores/auth', () => ({
  useAuthStore: () => ({
    can: (permission: string) =>
      permission === 'knowledge:manage' ? access.manage : permission === 'knowledge:read' ? access.read : false
  })
}))

vi.mock('@/ui/composables/toast', () => ({ toast }))

vi.mock('@/ui/components/UiDrawer.vue', async () => {
  const { defineComponent, h } = await import('vue')
  return {
    default: defineComponent({
      props: { open: Boolean, title: { type: String, default: '' } },
      emits: ['close'],
      setup(props, { slots, emit }) {
        return () =>
          props.open
            ? h('section', { class: 'drawer-stub', 'aria-label': props.title }, [
                h('button', { class: 'drawer-close-test', type: 'button', onClick: () => emit('close') }, '关闭'),
                slots.default?.()
              ])
            : null
      }
    })
  }
})

vi.mock('@/ui/components/UiModal.vue', async () => {
  const { defineComponent, h } = await import('vue')
  return {
    default: defineComponent({
      props: { open: Boolean, title: { type: String, default: '' } },
      emits: ['close'],
      setup(props, { slots, emit }) {
        return () =>
          props.open
            ? h('section', { class: 'modal-stub', 'aria-label': props.title }, [
                h('h2', props.title),
                h('button', { class: 'modal-close-test', type: 'button', onClick: () => emit('close') }, '关闭'),
                slots.default?.(),
                slots.footer?.()
              ])
            : null
      }
    })
  }
})

const documents: DocumentListItem[] = [
  {
    id: 1,
    title: '文档 A',
    category: 'SOP',
    status: 'DRAFT',
    activeVersionNo: null,
    chunkCount: 2,
    updatedAt: '2026-12-04T08:30:00'
  },
  {
    id: 2,
    title: '文档 B',
    category: 'TRAINING',
    status: 'PUBLISHED',
    activeVersionNo: 1,
    chunkCount: 3,
    updatedAt: '2026-12-04T09:30:00'
  }
]

const documentA: KnowledgeDocument = {
  id: 1,
  title: '文档 A',
  category: 'SOP',
  status: 'DRAFT',
  activeVersionId: null,
  versions: [
    {
      id: 11,
      versionNo: 1,
      ingestStatus: 'READY',
      publishStatus: 'UNPUBLISHED',
      chunkCount: 2,
      hasFile: false
    }
  ],
  updatedAt: '2026-12-04T08:30:00'
}

const documentB: KnowledgeDocument = {
  id: 2,
  title: '文档 B',
  category: 'TRAINING',
  status: 'PUBLISHED',
  activeVersionId: 22,
  activeVersion: { id: 22, versionNo: 1, chunkCount: 3 },
  versions: [
    {
      id: 22,
      versionNo: 1,
      ingestStatus: 'READY',
      publishStatus: 'PUBLISHED',
      chunkCount: 3,
      hasFile: false
    }
  ],
  updatedAt: '2026-12-04T09:30:00'
}

function contentFor(versionId: number): KnowledgeContent {
  const isA = versionId === 11 || versionId === 12
  return {
    documentId: isA ? 1 : 2,
    versionId,
    versionNo: versionId === 12 ? 2 : 1,
    title: isA ? '文档 A' : '文档 B',
    publishStatus: isA ? 'UNPUBLISHED' : 'PUBLISHED',
    sourceText: versionId === 12 ? 'A 第二版正文' : isA ? 'A 正文' : 'B 正文',
    hasFile: false
  }
}

const mounted: Array<{ app: App; root: HTMLElement }> = []

async function flush(): Promise<void> {
  for (let index = 0; index < 8; index += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

async function mountPage(): Promise<HTMLElement> {
  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(KnowledgeView)
  app.mount(root)
  mounted.push({ app, root })
  await flush()
  return root
}

function deferred<T>() {
  let resolve!: (value: T | PromiseLike<T>) => void
  const promise = new Promise<T>((done) => (resolve = done))
  return { promise, resolve }
}

function button(root: ParentNode, text: string): HTMLButtonElement {
  const match = Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find((item) =>
    item.textContent?.includes(text)
  )
  expect(match, `button containing ${text}`).toBeDefined()
  return match!
}

async function openDocument(root: HTMLElement, index: number): Promise<void> {
  root.querySelectorAll<HTMLButtonElement>('.document-title')[index].click()
  await flush()
}

async function showVersions(root: HTMLElement): Promise<void> {
  button(root, '版本管理').click()
  await flush()
}

async function publishOpenVersion(root: HTMLElement): Promise<void> {
  await showVersions(root)
  button(root, '发布此版本').click()
  await flush()
}

async function setInput(element: HTMLInputElement | HTMLTextAreaElement, value: string): Promise<void> {
  element.value = value
  element.dispatchEvent(new Event('input', { bubbles: true }))
  await nextTick()
}

beforeEach(() => {
  access.read = true
  access.manage = true
  vi.clearAllMocks()
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  vi.mocked(knowledgeApi.list).mockReset().mockResolvedValue(documents)
  vi.mocked(knowledgeApi.get)
    .mockReset()
    .mockImplementation((id) => Promise.resolve(id === 1 ? documentA : documentB))
  vi.mocked(knowledgeApi.content)
    .mockReset()
    .mockImplementation((versionId) => Promise.resolve(contentFor(versionId)))
  vi.mocked(knowledgeApi.create).mockReset().mockResolvedValue({ id: 3 })
  vi.mocked(knowledgeApi.upload).mockReset().mockResolvedValue({ id: 3, versionId: 31 })
  vi.mocked(knowledgeApi.createVersion).mockReset().mockResolvedValue({ id: 12 })
  vi.mocked(knowledgeApi.retry).mockReset().mockResolvedValue(undefined)
  vi.mocked(knowledgeApi.remove).mockReset().mockResolvedValue(undefined)
  vi.mocked(knowledgeApi.publish).mockReset().mockResolvedValue(undefined)
  vi.mocked(knowledgeApi.unpublish).mockReset().mockResolvedValue(undefined)
})

afterEach(() => {
  while (mounted.length) {
    const { app, root } = mounted.pop()!
    app.unmount()
    root.remove()
  }
  vi.restoreAllMocks()
})

describe('新知识库目录与权限', () => {
  it('保留状态语义、未知状态原文与本地组合筛选', () => {
    expect(statusOf(documentStatus, 'DRAFT')).toEqual({ label: '草稿', tone: 'amber' })
    expect(statusOf(ingestStatus, 'FAILED')).toEqual({ label: '导入失败', tone: 'coral' })
    expect(statusOf(publishStatus, 'RETIRED')).toEqual({ label: '已下线', tone: 'neutral' })
    expect(statusOf(publishStatus, 'FUTURE_STATUS')).toEqual({
      label: 'FUTURE_STATUS',
      tone: 'neutral'
    })
    expect(filterKnowledgeDocuments(documents, '培训', 'ALL', 'ALL').map((item) => item.id)).toEqual([2])
    expect(filterKnowledgeDocuments(documents, '', 'SOP', 'DRAFT').map((item) => item.id)).toEqual([1])
  })

  it('搜索和清除筛选不新增列表请求', async () => {
    const root = await mountPage()
    expect(root.querySelector('.document-title')?.textContent).toContain('文档 A')
    expect(root.querySelector('.knowledge-table tbody tr')?.textContent).toContain('2')
    expect(root.textContent).toContain('检索片段')
    await setInput(root.querySelector('input[type="search"]')!, '培训')
    expect(root.querySelectorAll('.document-title')).toHaveLength(1)
    expect(root.querySelector('.document-title')?.textContent).toContain('文档 B')
    button(root, '清除筛选').click()
    await flush()
    expect(root.querySelectorAll('.document-title')).toHaveLength(2)
    expect(knowledgeApi.list).toHaveBeenCalledTimes(1)
  })

  it('只读账号只加载当前发布版，且不显示任何管理入口', async () => {
    access.manage = false
    const root = await mountPage()
    expect(root.textContent).not.toContain('粘贴正文')
    expect(root.textContent).not.toContain('上传文档')
    await openDocument(root, 1)
    expect(root.querySelector('.document-body')?.textContent).toContain('B 正文')
    expect(root.textContent).not.toContain('编辑正文')
    expect(root.textContent).not.toContain('版本管理')
    expect(root.querySelector('select[aria-label="选择文档版本"]')).toBeNull()
    expect(vi.mocked(knowledgeApi.content).mock.calls.map(([id]) => id)).toEqual([22])
  })
})

describe('阅读与变更请求代次', () => {
  it('打开另一文档后忽略上一文档的延迟发布刷新，不混用正文版本', async () => {
    const staleRefresh = deferred<KnowledgeDocument>()
    let documentARequests = 0
    vi.mocked(knowledgeApi.get).mockImplementation((id) => {
      if (id !== 1) return Promise.resolve(documentB)
      documentARequests += 1
      return documentARequests === 1 ? Promise.resolve(documentA) : staleRefresh.promise
    })
    const root = await mountPage()
    await openDocument(root, 0)
    await publishOpenVersion(root)
    expect(documentARequests).toBe(2)

    await openDocument(root, 1)
    expect(root.querySelector('.detail-title')?.textContent).toBe('文档 B')
    expect(root.querySelector('.document-body')?.textContent).toContain('B 正文')

    staleRefresh.resolve({ ...documentA, title: '文档 A 的旧刷新结果', status: 'PUBLISHED' })
    await flush()
    expect(root.querySelector('.detail-title')?.textContent).toBe('文档 B')
    expect(root.querySelector('.document-body')?.textContent).toContain('B 正文')
    expect(vi.mocked(knowledgeApi.content).mock.calls.map(([id]) => id)).toEqual([11, 22])
  })

  it('关闭抽屉使尚未完成的发布后刷新失效', async () => {
    const staleRefresh = deferred<KnowledgeDocument>()
    let documentARequests = 0
    vi.mocked(knowledgeApi.get).mockImplementation((id) => {
      if (id !== 1) return Promise.resolve(documentB)
      documentARequests += 1
      return documentARequests === 1 ? Promise.resolve(documentA) : staleRefresh.promise
    })
    const root = await mountPage()
    await openDocument(root, 0)
    await publishOpenVersion(root)
    root.querySelector<HTMLButtonElement>('.drawer-close-test')!.click()
    await flush()

    staleRefresh.resolve({ ...documentA, title: '关闭后不应显示的文档 A' })
    await flush()
    expect(root.querySelector('.detail-title')).toBeNull()
    expect(vi.mocked(knowledgeApi.content).mock.calls.map(([id]) => id)).toEqual([11])
  })

  it('快速切换版本时只显示最后一次正文响应', async () => {
    const staleContent = deferred<KnowledgeContent>()
    const twoVersions: KnowledgeDocument = {
      ...documentA,
      versions: [{ ...documentA.versions[0], id: 12, versionNo: 2 }, documentA.versions[0]]
    }
    vi.mocked(knowledgeApi.get).mockResolvedValue(twoVersions)
    vi.mocked(knowledgeApi.content).mockImplementation((id) =>
      id === 12 ? staleContent.promise : Promise.resolve(contentFor(id))
    )
    const root = await mountPage()
    await openDocument(root, 0)
    const select = root.querySelector<HTMLSelectElement>('select[aria-label="选择文档版本"]')!
    select.value = '11'
    select.dispatchEvent(new Event('change', { bubbles: true }))
    await flush()
    expect(root.querySelector('.document-body')?.textContent).toContain('A 正文')

    staleContent.resolve({ ...contentFor(12), sourceText: '过期第二版正文' })
    await flush()
    expect(root.querySelector('.document-body')?.textContent).toContain('A 正文')
    expect(root.querySelector('.document-body')?.textContent).not.toContain('过期第二版正文')
  })
})

describe('知识库完整变更流程', () => {
  it('创建保留精确请求体并刷新目录', async () => {
    const root = await mountPage()
    button(root, '粘贴正文').click()
    await flush()
    const modal = root.querySelector('.modal-stub[aria-label="新增知识文档"]')!
    const inputs = modal.querySelectorAll<HTMLInputElement>('input.ui-input')
    await setInput(inputs[0], '  新文档  ')
    await setInput(inputs[1], '适用范围')
    await setInput(modal.querySelector('textarea')!, '## 正文')
    button(modal, '创建并导入').click()
    await flush()

    expect(knowledgeApi.create).toHaveBeenCalledWith({
      title: '新文档',
      description: '适用范围',
      category: 'SOP',
      sourceText: '## 正文'
    })
    expect(knowledgeApi.list).toHaveBeenCalledTimes(2)
    expect(root.querySelector('.modal-stub[aria-label="新增知识文档"]')).toBeNull()
  })

  it('多文件逐个上传，保留失败文件并报告成功数量', async () => {
    vi.mocked(knowledgeApi.upload)
      .mockResolvedValueOnce({ id: 3, versionId: 31 })
      .mockRejectedValueOnce(new Error('第二份格式错误'))
    const root = await mountPage()
    button(root, '上传文档').click()
    await flush()
    const modal = root.querySelector('.modal-stub[aria-label="上传知识文档"]')!
    const category = modal.querySelector<HTMLSelectElement>('select')!
    category.value = 'TRAINING'
    category.dispatchEvent(new Event('change', { bubbles: true }))
    await nextTick()
    const first = new File(['first'], '第一份.md', { type: 'text/markdown' })
    const second = new File(['second'], '第二份.txt', { type: 'text/plain' })
    const input = modal.querySelector<HTMLInputElement>('input[type="file"]')!
    Object.defineProperty(input, 'files', { configurable: true, value: [first, second] })
    input.dispatchEvent(new Event('change', { bubbles: true }))
    await flush()
    button(modal, '上传并建立索引').click()
    await flush()

    expect(vi.mocked(knowledgeApi.upload).mock.calls.map(([file, value]) => [file.name, value])).toEqual([
      ['第一份.md', 'TRAINING'],
      ['第二份.txt', 'TRAINING']
    ])
    expect(root.textContent).toContain('第二份格式错误')
    expect(root.textContent).not.toContain('第一份.md')
    expect(toast.success).toHaveBeenCalledWith('已提交 1 份文档，索引完成后自动发布')
  })

  it('编辑始终基于最新版本创建自动发布的新版本', async () => {
    const root = await mountPage()
    await openDocument(root, 0)
    button(root, '编辑正文').click()
    await flush()
    const modal = root.querySelector('.modal-stub[aria-label="编辑正文"]')!
    await setInput(modal.querySelector('textarea')!, '## 更新正文')
    button(modal, '保存并更新索引').click()
    await flush()

    expect(knowledgeApi.createVersion).toHaveBeenCalledWith(1, {
      sourceText: '## 更新正文',
      baseVersionId: 11,
      autoPublish: true
    })
    expect(knowledgeApi.content).toHaveBeenCalledWith(12)
    expect(root.querySelector('#knowledge-versions-panel')).not.toBeNull()
  })

  it('失败版本可重试索引并刷新当前正文', async () => {
    const failed = {
      ...documentA,
      versions: [{ ...documentA.versions[0], ingestStatus: 'FAILED' as const, errorMessage: '向量服务不可用' }]
    }
    vi.mocked(knowledgeApi.get).mockResolvedValue(failed)
    const root = await mountPage()
    await openDocument(root, 0)
    await showVersions(root)
    button(root, '重试索引').click()
    await flush()
    expect(knowledgeApi.retry).toHaveBeenCalledWith(11)
    expect(vi.mocked(knowledgeApi.content).mock.calls.map(([id]) => id)).toEqual([11, 11])
  })

  it('下线和删除保留确认、精确 id 与关闭行为', async () => {
    const root = await mountPage()
    await openDocument(root, 1)
    await showVersions(root)
    button(root, '确认下线').click()
    await flush()
    expect(window.confirm).toHaveBeenCalledWith('下线后问答将不再检索该文档，确认继续？')
    expect(knowledgeApi.unpublish).toHaveBeenCalledWith(2)

    button(root, '删除文档').click()
    await flush()
    expect(window.confirm).toHaveBeenCalledWith('删除「文档 B」及其所有版本？')
    expect(knowledgeApi.remove).toHaveBeenCalledWith(2)
    expect(root.querySelector('.drawer-stub')).toBeNull()
  })
})

describe('安全正文', () => {
  it('保留 Markdown 排版并清除脚本、事件和危险链接', async () => {
    vi.mocked(knowledgeApi.content).mockResolvedValue({
      ...contentFor(11),
      sourceText:
        '# 护理规范\n\n<script>alert(1)</script><img src=x onerror=alert(1)>\n\n[危险](javascript:alert)\n\n[参考](https://example.com)'
    })
    const root = await mountPage()
    await openDocument(root, 0)
    const article = root.querySelector('.document-body')!
    expect(article.querySelector('h1')?.textContent).toBe('护理规范')
    expect(article.querySelector('script')).toBeNull()
    expect(article.querySelector('img')).toBeNull()
    expect(article.querySelector('a[href^="javascript:"]')).toBeNull()
    expect(article.querySelectorAll('a')).toHaveLength(1)
    const safeLink = article.querySelector('a')!
    expect(safeLink.getAttribute('href')).toBe('https://example.com')
    expect(safeLink.getAttribute('rel')).toBe('noopener noreferrer')
    expect(safeLink.getAttribute('target')).toBe('_blank')
  })
})

it('PDF 和 DOCX 走原件上传，拒绝空文件、非白名单与过大文件，保留逐份结果', async () => {
  const root = await mountPage()
  button(root, '上传文档').click()
  await flush()
  const input = root.querySelector<HTMLInputElement>('input[type="file"]')!
  expect(input.accept).toBe('.pdf,.docx,.md,.txt')
  const large = new File(['data'], '大文件.pdf')
  Object.defineProperty(large, 'size', { value: 21 * 1024 * 1024 })
  Object.defineProperty(input, 'files', {
    value: [
      new File(['data'], '文档.PDF'),
      new File(['data'], '资料.docx'),
      new File([], '空.txt'),
      new File(['bad'], '旧版.doc'),
      large
    ]
  })
  input.dispatchEvent(new Event('change', { bubbles: true }))
  await flush()
  button(root, '上传并建立索引').click()
  await flush()
  expect(vi.mocked(knowledgeApi.upload).mock.calls.map(([file]) => file.name)).toEqual(['文档.PDF', '资料.docx'])
  expect(root.textContent).toContain('文件内容为空')
  expect(root.textContent).toContain('超过 20 MiB')
  expect(root.textContent).toContain('请选择 PDF')
})

it('拖入知识文档只更新待选列表，允许逐个移除，必须确认才能上传', async () => {
  const root = await mountPage()
  button(root, '上传文档').click()
  await flush()
  const zone = root.querySelector<HTMLElement>('.upload-zone')!
  const dataTransfer = { types: ['Files'], files: [new File(['a'], '甲.md'), new File(['b'], '乙.txt')] }
  function drag(type: string) {
    const event = new Event(type, { bubbles: true, cancelable: true })
    Object.defineProperty(event, 'dataTransfer', { value: dataTransfer })
    zone.dispatchEvent(event)
    expect(event.defaultPrevented).toBe(true)
  }
  drag('dragover')
  await nextTick()
  expect(zone.classList.contains('is-dragging')).toBe(true)
  drag('drop')
  await nextTick()
  expect(zone.classList.contains('is-dragging')).toBe(false)
  expect(root.querySelectorAll('.upload-file')).toHaveLength(2)
  root.querySelector<HTMLElement>('[aria-label="移除 甲.md"]')!.click()
  await nextTick()
  expect(knowledgeApi.upload).not.toHaveBeenCalled()
  button(root, '上传并建立索引').click()
  await flush()
  expect(vi.mocked(knowledgeApi.upload).mock.calls.map(([file]) => file.name)).toEqual(['乙.txt'])
})

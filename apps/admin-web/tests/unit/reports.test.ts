import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'

vi.mock('@/stores/auth', () => ({
  useAuthStore: () => ({ can: () => true })
}))
vi.mock('../../src/features/reports/api/reports', () => ({
  reportsApi: {
    list: vi.fn(),
    result: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    upload: vi.fn(),
    saveInput: vi.fn(),
    createRevision: vi.fn(),
    submit: vi.fn(),
    review: vi.fn()
  }
}))
vi.mock('@/shared/api/residents', () => ({
  residentsApi: { list: vi.fn() }
}))
vi.mock('../../src/ui/components/UiModal.vue', async () => {
  const { defineComponent, h } = await import('vue')
  return {
    default: defineComponent({
      props: { open: Boolean, title: { type: String, default: '' } },
      setup(props, { slots }) {
        return () =>
          props.open
            ? h('div', { class: 'dialog-stub' }, [h('h2', props.title), slots.default?.(), slots.footer?.()])
            : null
      }
    })
  }
})

import ReportDetailPage from '../../src/ui/pages/reports/ReportDetailPage.vue'
import ReportListPage from '../../src/ui/pages/reports/ReportListPage.vue'
import { MAX_REPORT_FILE_BYTES, validateReportFile } from '../../src/features/reports/composables/useReportInput'
import { reportsApi, type Report } from '../../src/features/reports/api/reports'
import { residentsApi, type Resident } from '../../src/shared/api/residents'
import type { PageResult } from '../../src/shared/types'

type Mounted = { app: App; host: HTMLElement; active: boolean }
const mounted: Mounted[] = []

function mount(component: object, props: Record<string, unknown> = {}) {
  const host = document.createElement('div')
  document.body.append(host)
  const app = createApp(component, props)
  const record: Mounted = { app, host, active: true }
  mounted.push(record)
  app.mount(host)
  return record
}

function unmount(record: Mounted) {
  if (!record.active) return
  record.app.unmount()
  record.active = false
}

async function flush() {
  for (let index = 0; index < 8; index += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

function makeReport(overrides: Partial<Report> = {}): Report {
  return {
    id: 7,
    residentId: 9,
    residentName: '测试老人',
    title: '年度体检报告',
    currentRevision: 3,
    executionStatus: 'FAILED',
    reviewStatus: 'NOT_READY',
    currentAttempt: 1,
    currentResultVersion: 0,
    version: 8,
    currentInput: {
      revision: 3,
      status: 'LOCKED',
      manualText: '已保存的报告原文',
      files: [
        {
          fileId: 11,
          originalName: 'stored.pdf',
          contentType: 'application/pdf',
          sizeBytes: 128
        }
      ],
      locked: true
    },
    reviews: [],
    ...overrides
  }
}

function makeEditableReport(overrides: Partial<Report> = {}): Report {
  return makeReport({
    executionStatus: 'DRAFT',
    currentInput: { revision: 3, status: 'DRAFT', manualText: '', files: [], locked: false },
    ...overrides
  })
}

function makeResident(): Resident {
  return {
    id: 9,
    residentNo: 'R-009',
    name: '测试老人',
    gender: 'OTHER',
    status: 'ACTIVE',
    caregivers: []
  }
}

function button(view: Mounted, text: string): HTMLButtonElement {
  const match = Array.from(view.host.querySelectorAll('button')).find((item) => item.textContent?.includes(text))
  if (!match) throw new Error(`找不到按钮：${text}`)
  return match as HTMLButtonElement
}

function chooseFile(view: Mounted, file: File) {
  const input = view.host.querySelector('input[type="file"]') as HTMLInputElement
  Object.defineProperty(input, 'files', { configurable: true, value: [file] })
  input.dispatchEvent(new Event('change', { bubbles: true }))
}

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((resolvePromise, rejectPromise) => {
    resolve = resolvePromise
    reject = rejectPromise
  })
  return { promise, resolve, reject }
}

beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(reportsApi.list).mockResolvedValue({ items: [], total: 0, page: 1, size: 20 })
  vi.mocked(reportsApi.get).mockResolvedValue(makeReport())
  vi.mocked(reportsApi.upload).mockResolvedValue({ id: 21, originalName: 'report.txt', sha256: 'hash' })
  vi.mocked(reportsApi.saveInput).mockResolvedValue(undefined)
  vi.mocked(reportsApi.createRevision).mockResolvedValue({ revision: 4 })
  vi.mocked(reportsApi.submit).mockResolvedValue({
    reportId: 7,
    revision: 3,
    attempt: 2,
    executionStatus: 'QUEUED'
  })
  vi.mocked(reportsApi.review).mockResolvedValue(undefined)
  vi.mocked(residentsApi.list).mockResolvedValue({ items: [], total: 0, page: 1, size: 100 })
})

afterEach(() => {
  mounted.splice(0).forEach((record) => {
    unmount(record)
    record.host.remove()
  })
  vi.useRealTimers()
})

describe('净室报告输入与不可变版本', () => {
  it('原生文件 input 直接上传 File，并显示服务端返回的文件元数据', async () => {
    vi.mocked(reportsApi.get).mockResolvedValue(makeEditableReport())
    const view = mount(ReportDetailPage, { reportId: 7 })
    await flush()
    const raw = new File(['report'], 'report.txt', { type: 'text/plain' })

    chooseFile(view, raw)
    await flush()

    expect(reportsApi.upload).toHaveBeenCalledTimes(1)
    expect(reportsApi.upload).toHaveBeenCalledWith(raw)
    expect(view.host.querySelector('.file-list')?.textContent).toContain('report.txt')
    expect(view.host.querySelector('.file-list')?.textContent).toContain('0.0 KB')
    expect(view.host.querySelector('.upload-message')?.textContent).toContain('文件已上传')
  })

  it('20 MiB 校验在 API 前执行，并允许修正选择后重试', async () => {
    vi.mocked(reportsApi.get).mockResolvedValue(makeEditableReport())
    const view = mount(ReportDetailPage, { reportId: 7 })
    await flush()
    const oversized = new File(['x'], 'too-large.pdf')
    Object.defineProperty(oversized, 'size', { value: MAX_REPORT_FILE_BYTES + 1 })

    chooseFile(view, oversized)
    await flush()

    expect(validateReportFile(oversized)).toBe('单个文件不能超过 20 MiB')
    expect(reportsApi.upload).not.toHaveBeenCalled()
    expect(view.host.querySelector('.upload-message.is-error')?.textContent).toContain('20 MiB')

    const valid = new File(['ok'], 'valid.pdf')
    chooseFile(view, valid)
    await flush()
    expect(reportsApi.upload).toHaveBeenCalledWith(valid)
    expect(view.host.querySelector('.upload-message.is-error')).toBeNull()
  })

  it('FAILED 的已持久化 revision 可直接重试，不保存草稿或创建新 revision', async () => {
    const view = mount(ReportDetailPage, { reportId: 7 })
    await flush()

    const retry = button(view, '重新提交第 3 版输入')
    const manual = view.host.querySelector('#report-manual-text') as HTMLTextAreaElement
    expect(retry.disabled).toBe(false)
    expect(manual.value).toBe('已保存的报告原文')
    expect(manual.disabled).toBe(true)
    expect(view.host.textContent).toContain('stored.pdf')

    retry.click()
    await flush()

    expect(reportsApi.submit).toHaveBeenCalledWith(7)
    expect(reportsApi.saveInput).not.toHaveBeenCalled()
    expect(reportsApi.createRevision).not.toHaveBeenCalled()
  })

  it('NEEDS_INPUT 保留旧版只读内容，并用非空表单创建新 revision', async () => {
    vi.mocked(reportsApi.get).mockResolvedValue(makeReport({ executionStatus: 'NEEDS_INPUT' }))
    const view = mount(ReportDetailPage, { reportId: 7 })
    await flush()

    const submitButton = button(view, '保存为新版本并提交')
    const manual = view.host.querySelector('#report-manual-text') as HTMLTextAreaElement
    expect(view.host.querySelector('.archived-input')?.textContent).toContain('已保存的报告原文')
    expect(view.host.querySelector('.archived-input')?.textContent).toContain('stored.pdf')
    expect(manual.value).toBe('')
    expect(manual.disabled).toBe(false)
    expect(submitButton.disabled).toBe(true)

    manual.value = '补充清晰原文'
    manual.dispatchEvent(new Event('input', { bubbles: true }))
    await flush()
    expect(submitButton.disabled).toBe(false)
    submitButton.click()
    await flush()

    expect(reportsApi.createRevision).toHaveBeenCalledWith(7, {
      manualText: '补充清晰原文',
      metrics: [],
      fileIds: []
    })
    expect(reportsApi.saveInput).not.toHaveBeenCalled()
    expect(reportsApi.submit).toHaveBeenCalledWith(7)
  })

  it('主管要求补充与 AI 无法读取使用不同提示，但都要求新 revision', async () => {
    vi.mocked(reportsApi.get).mockResolvedValue(
      makeReport({ executionStatus: 'SUCCEEDED', reviewStatus: 'NEEDS_MORE_INPUT', summary: '真实摘要' })
    )
    const view = mount(ReportDetailPage, { reportId: 7 })
    await flush()

    expect(view.host.querySelector('.revision-notice')?.textContent).toContain('主管要求补充资料')
    expect(view.host.querySelector('.archived-input')).not.toBeNull()
    expect(button(view, '保存为新版本并提交').disabled).toBe(true)
    expect(view.host.querySelector('.summary-text')?.textContent).toBe('真实摘要')
  })
})

describe('净室报告加载、竞态与轮询', () => {
  it('初始详情失败显示持久错误，重试成功后恢复完整内容', async () => {
    vi.mocked(reportsApi.get)
      .mockRejectedValueOnce({ message: '网络连接失败，请检查网络后重试', status: 0 })
      .mockResolvedValueOnce(makeReport())
    const view = mount(ReportDetailPage, { reportId: 7 })
    await flush()

    expect(view.host.querySelector('.detail-load-state')?.textContent).toContain('报告加载失败')
    expect(view.host.querySelector('.detail-load-state')?.textContent).toContain('网络连接失败')
    expect(view.host.querySelector('.report-input')).toBeNull()
    expect(view.host.querySelector('.report-result')).toBeNull()

    button(view, '重新加载').click()
    await flush()

    expect(reportsApi.get).toHaveBeenCalledTimes(2)
    expect(view.host.querySelector('.detail-load-state')).toBeNull()
    expect(view.host.querySelector('.overview-heading h1')?.textContent).toBe('年度体检报告')
    expect(view.host.querySelector('.report-input')).not.toBeNull()
    expect(view.host.querySelector('.report-result')).not.toBeNull()
  })

  it('404 使用明确的不可用状态而不是永久加载', async () => {
    vi.mocked(reportsApi.get).mockRejectedValue({ message: '报告不存在', status: 404 })
    const view = mount(ReportDetailPage, { reportId: 7 })
    await flush()

    expect(view.host.querySelector('#detail-error-title')?.textContent).toContain('报告不存在或已被移除')
    expect(view.host.querySelector('.detail-loading')).toBeNull()
    expect(view.host.querySelector('.report-result')).toBeNull()
  })

  it('详情请求在卸载后完成时不会重建轮询定时器', async () => {
    vi.useFakeTimers()
    const pending = deferred<Report>()
    vi.mocked(reportsApi.get).mockReturnValue(pending.promise)
    const view = mount(ReportDetailPage, { reportId: 7 })
    expect(reportsApi.get).toHaveBeenCalledTimes(1)

    unmount(view)
    pending.resolve(makeReport({ executionStatus: 'RUNNING' }))
    await flush()

    expect(vi.getTimerCount()).toBe(0)
    await vi.advanceTimersByTimeAsync(10_000)
    expect(reportsApi.get).toHaveBeenCalledTimes(1)
  })

  it('分析中每 4 秒轮询，到达终态后停止', async () => {
    vi.useFakeTimers()
    vi.mocked(reportsApi.get)
      .mockResolvedValueOnce(makeReport({ executionStatus: 'RUNNING' }))
      .mockResolvedValueOnce(makeReport({ executionStatus: 'SUCCEEDED', reviewStatus: 'PENDING', summary: '完成' }))
    mount(ReportDetailPage, { reportId: 7 })
    await flush()
    expect(vi.getTimerCount()).toBe(1)

    await vi.advanceTimersByTimeAsync(4000)
    await flush()
    expect(reportsApi.get).toHaveBeenCalledTimes(2)
    expect(vi.getTimerCount()).toBe(0)
  })

  it('列表旧请求后返回时不会覆盖新筛选结果', async () => {
    const first = deferred<PageResult<any>>()
    const second = deferred<PageResult<any>>()
    vi.mocked(reportsApi.list).mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
    const view = mount(ReportListPage)
    const select = view.host.querySelector('[aria-label="按审核状态筛选报告"]') as HTMLSelectElement
    select.value = 'PENDING'
    select.dispatchEvent(new Event('change', { bubbles: true }))

    second.resolve({
      items: [
        {
          id: 8,
          residentId: 9,
          title: '新筛选结果',
          executionStatus: 'SUCCEEDED',
          reviewStatus: 'PENDING',
          currentRevision: 1
        }
      ],
      total: 1,
      page: 1,
      size: 20
    })
    await flush()
    first.resolve({ items: [], total: 0, page: 1, size: 20 })
    await flush()

    expect(view.host.textContent).toContain('新筛选结果')
    expect(view.host.textContent).not.toContain('还没有体检报告')
  })
})

describe('净室报告审核版本与候选人', () => {
  it('审核请求绑定打开弹窗时的 revision、attempt 和 resultVersion', async () => {
    vi.mocked(reportsApi.get).mockResolvedValue(
      makeReport({
        executionStatus: 'SUCCEEDED',
        reviewStatus: 'PENDING',
        currentAttempt: 2,
        currentResultVersion: 5,
        summary: '服务端摘要'
      })
    )
    const view = mount(ReportDetailPage, { reportId: 7 })
    await flush()

    button(view, '确认结果').click()
    await flush()
    expect(view.host.querySelector('.review-version')?.textContent).toContain('r3')
    expect(view.host.querySelector('.review-version')?.textContent).toContain('v5')
    button(view, '确认当前结果').click()
    await flush()

    expect(reportsApi.review).toHaveBeenCalledWith(7, 'CONFIRMED', undefined, {
      revision: 3,
      attempt: 2,
      resultVersion: 5,
      version: 8
    })
  })

  it('补充要求和驳回必须填写说明', async () => {
    vi.mocked(reportsApi.get).mockResolvedValue(
      makeReport({ executionStatus: 'SUCCEEDED', reviewStatus: 'PENDING', summary: '摘要' })
    )
    const view = mount(ReportDetailPage, { reportId: 7 })
    await flush()
    button(view, '要求补充资料').click()
    await flush()
    button(view, '提交补充要求').click()
    await flush()

    expect(reportsApi.review).not.toHaveBeenCalled()
    expect(view.host.querySelector('.review-error')?.textContent).toContain('请说明需要补充的资料')

    const comment = view.host.querySelector('.review-comment textarea') as HTMLTextAreaElement
    comment.value = '请补充糖化血红蛋白原报告'
    comment.dispatchEvent(new Event('input', { bubbles: true }))
    button(view, '提交补充要求').click()
    await flush()
    expect(reportsApi.review).toHaveBeenCalledWith(7, 'NEEDS_MORE_INPUT', '请补充糖化血红蛋白原报告', {
      revision: 3,
      attempt: 1,
      resultVersion: 0,
      version: 8
    })
  })

  it('审核 409 后刷新详情并关闭旧版本弹窗', async () => {
    vi.mocked(reportsApi.get)
      .mockResolvedValueOnce(makeReport({ executionStatus: 'SUCCEEDED', reviewStatus: 'PENDING', summary: '旧结果' }))
      .mockResolvedValueOnce(
        makeReport({
          executionStatus: 'SUCCEEDED',
          reviewStatus: 'CONFIRMED',
          currentAttempt: 2,
          currentResultVersion: 2,
          summary: '新结果'
        })
      )
    vi.mocked(reportsApi.review).mockRejectedValue({ status: 409, code: 'VERSION_CONFLICT', message: '版本冲突' })
    const view = mount(ReportDetailPage, { reportId: 7 })
    await flush()
    button(view, '确认结果').click()
    await flush()
    button(view, '确认当前结果').click()
    await flush()

    expect(reportsApi.get).toHaveBeenCalledTimes(2)
    expect(view.host.querySelector('.dialog-stub')).toBeNull()
    expect(view.host.querySelector('.ui-error')?.textContent).toContain('报告版本已变化')
    expect(view.host.querySelector('.summary-text')?.textContent).toBe('新结果')
  })

  it('报告入口的无障碍名称包含输入版本，两个状态轴分别展示', async () => {
    vi.mocked(reportsApi.list).mockResolvedValue({
      items: [
        {
          id: 7,
          residentId: 9,
          residentName: '测试老人',
          title: '年度体检报告',
          executionStatus: 'FAILED',
          reviewStatus: 'NOT_READY',
          currentRevision: 3
        }
      ],
      total: 1,
      page: 1,
      size: 20
    })
    const view = mount(ReportListPage)
    await flush()

    expect(view.host.querySelector('.report-cell')?.getAttribute('aria-label')).toBe(
      '查看报告：年度体检报告，第 3 版输入'
    )
    expect(view.host.querySelector('tbody')?.textContent).toContain('分析失败')
    expect(view.host.querySelector('tbody')?.textContent).toContain('不可审核')
  })

  it('老人候选失败会在新建弹窗显示错误，重试并填写必填项后可创建', async () => {
    vi.mocked(residentsApi.list)
      .mockRejectedValueOnce({ message: '候选人服务暂不可用' })
      .mockResolvedValueOnce({ items: [makeResident()], total: 1, page: 1, size: 100 })
    const view = mount(ReportListPage)
    await flush()

    button(view, '新建报告').click()
    await flush()
    expect(view.host.querySelector('.resident-load-error')?.textContent).toContain('候选人服务暂不可用')
    const create = button(view, '创建报告')
    expect(create.disabled).toBe(true)

    button(view, '重试').click()
    await flush()
    expect(residentsApi.list).toHaveBeenCalledTimes(2)
    expect(view.host.querySelector('.resident-load-error')).toBeNull()

    const resident = view.host.querySelector('[aria-label="选择报告所属老人"]') as HTMLSelectElement
    resident.value = '9'
    resident.dispatchEvent(new Event('change', { bubbles: true }))
    const title = view.host.querySelector('#new-report-title') as HTMLInputElement
    title.value = '十二月体检'
    title.dispatchEvent(new Event('input', { bubbles: true }))
    await flush()

    expect(view.host.textContent).toContain('测试老人（R-009）')
    expect(create.disabled).toBe(false)
  })
})

describe('报告依据只展示当前版本', () => {
  const evidence = {
    reportId: 7,
    inputRevision: 3,
    attempt: 1,
    resultVersion: 5,
    version: 8,
    abnormalItems: [{ name: '合成指标', rawValue: '12', unit: 'U' }],
    warnings: [{ code: 'CHECK', severity: 'REVIEW_REQUIRED', message: '请复核图片' }],
    sourceReferences: [{ fileId: '11', status: 'COMPLETE', charCount: 48, method: 'OCR' }],
    modelMetadata: { model: 'synthetic-model' }
  }
  it('展示关注项、来源、告警和模型信息', async () => {
    vi.mocked(reportsApi.get).mockResolvedValue(makeReport({ executionStatus: 'SUCCEEDED', currentResultVersion: 5 }))
    vi.mocked(reportsApi.result).mockResolvedValue(evidence)
    const view = mount(ReportDetailPage, { reportId: 7 })
    await flush()
    const text = view.host.querySelector('.evidence')?.textContent
    for (const value of ['合成指标', '图像识别', '请复核图片', 'synthetic-model']) expect(text).toContain(value)
  })
  it.each(['reportId', 'inputRevision', 'attempt', 'resultVersion', 'version'] as const)(
    '拒绝错位的 %s',
    async (key) => {
      vi.mocked(reportsApi.get).mockResolvedValue(makeReport({ executionStatus: 'SUCCEEDED', currentResultVersion: 5 }))
      vi.mocked(reportsApi.result).mockResolvedValue({ ...evidence, [key]: 88 })
      const view = mount(ReportDetailPage, { reportId: 7 })
      await flush()
      expect(view.host.textContent).toContain('报告版本已变化')
      expect(view.host.textContent).not.toContain('合成指标')
    }
  )
})

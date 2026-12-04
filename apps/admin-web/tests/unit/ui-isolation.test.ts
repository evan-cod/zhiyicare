import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { describe, expect, it } from 'vitest'

const cwd = process.cwd()
const root = existsSync(join(cwd, 'src/ui')) ? cwd : join(cwd, 'apps/admin-web')
const uiRoot = join(root, 'src/ui')

function sourceFiles(directory: string): string[] {
  return readdirSync(directory).flatMap((entry) => {
    const path = join(directory, entry)
    if (statSync(path).isDirectory()) return sourceFiles(path)
    return /\.(ts|vue|css)$/.test(entry) ? [path] : []
  })
}

describe('净室 UI 预览隔离', () => {
  it('展示层不导入旧页面、旧布局、旧视觉组件或 Element Plus', () => {
    const forbidden = [
      '@/layouts/',
      '@/shared/components/',
      '@/styles/global.css',
      'element-plus',
      '/features/auth/pages/',
      '/features/dashboard/pages/',
      '/features/dashboard/components/'
    ]
    for (const file of sourceFiles(uiRoot)) {
      const source = readFileSync(file, 'utf8')
      for (const pattern of forbidden) {
        expect(source, `${relative(root, file)} must not contain ${pattern}`).not.toContain(pattern)
      }
    }
  })

  it('只消费 --ui-* 设计变量或同文件局部变量，避免旧全局主题成为隐性依赖', () => {
    for (const file of sourceFiles(uiRoot)) {
      const source = readFileSync(file, 'utf8')
      const consumedTokens = [...source.matchAll(/var\(--([\w-]+)/g)].map((match) => match[1])
      const localTokens = new Set([...source.matchAll(/--([\w-]+)\s*:/g)].map((match) => match[1]))
      expect(
        consumedTokens.every((token) => token.startsWith('ui-') || localTokens.has(token)),
        relative(root, file)
      ).toBe(true)
    }
  })

  it('主应用是唯一 HTML 入口，只加载新基础样式', () => {
    const html = readFileSync(join(root, 'index.html'), 'utf8')
    const main = readFileSync(join(root, 'src/app/main.ts'), 'utf8')
    const vite = readFileSync(join(root, 'vite.config.ts'), 'utf8')
    expect(html).toContain('/src/app/main.ts')
    expect(main).toContain('@/ui/styles/foundation.css')
    expect(main).not.toContain('global.css')
    expect(main).not.toContain('element')
    expect(vite).not.toContain('ui-preview.html')
    expect(existsSync(join(root, 'ui-preview.html'))).toBe(false)
  })
})

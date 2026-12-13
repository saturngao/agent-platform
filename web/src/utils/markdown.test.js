import { describe, expect, it } from 'vitest'
import { renderMarkdown } from '@/utils/markdown'

describe('utils/markdown', () => {
  it('returns an empty string for empty input', () => {
    expect(renderMarkdown('')).toBe('')
    expect(renderMarkdown(null)).toBe('')
    expect(renderMarkdown(undefined)).toBe('')
  })

  it('renders headings, lists and emphasis', () => {
    const html = renderMarkdown('# 标题\n\n- 一\n- 二\n\n**加粗**')
    expect(html).toContain('<h1>标题</h1>')
    expect(html).toContain('<li>一</li>')
    expect(html).toContain('<strong>加粗</strong>')
  })

  it('converts single newlines to line breaks', () => {
    expect(renderMarkdown('第一行\n第二行')).toContain('<br>')
  })

  it('escapes raw html instead of injecting it', () => {
    const html = renderMarkdown('<script>alert(1)</script>')
    expect(html).not.toContain('<script>')
    expect(html).toContain('&lt;script&gt;')
  })

  it('highlights fenced code blocks with a known language', () => {
    const html = renderMarkdown('```js\nconst a = 1\n```')
    expect(html).toContain('<pre class="hljs"><code>')
    expect(html).toContain('hljs-keyword')
  })

  it('falls back to escaped output for an unknown language', () => {
    const html = renderMarkdown('```notalang\n<b>x</b>\n```')
    expect(html).toContain('<pre class="hljs"><code>')
    expect(html).toContain('&lt;b&gt;x&lt;/b&gt;')
  })

  it('linkifies bare urls', () => {
    expect(renderMarkdown('see https://example.com')).toContain('href="https://example.com"')
  })
})

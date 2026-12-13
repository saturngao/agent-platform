import MarkdownIt from 'markdown-it'
import hljs from 'highlight.js'

/**
 * 共享 Markdown 渲染工具。
 *
 * 复用已安装的 markdown-it + highlight.js，供 wiki 等新页面使用；
 * 现有三处页面内的 renderMd 实现保持不变。
 *
 * 安全：html: false，原始 HTML 一律转义，避免 v-html 注入。
 */
const md = new MarkdownIt({
  html: false,
  linkify: true,
  breaks: true,
  highlight(code, lang) {
    if (lang && hljs.getLanguage(lang)) {
      try {
        return '<pre class="hljs"><code>' + hljs.highlight(code, { language: lang, ignoreIllegals: true }).value + '</code></pre>'
      } catch (e) {
        /* 忽略，退回转义输出 */
      }
    }
    return '<pre class="hljs"><code>' + md.utils.escapeHtml(code) + '</code></pre>'
  }
})

/**
 * 渲染 Markdown 文本为 HTML
 * @param {string} text
 * @returns {string} 空输入返回空串
 */
export function renderMarkdown(text) {
  if (!text) return ''
  return md.render(String(text))
}

/** 底层 MarkdownIt 实例（需要自定义渲染规则时使用） */
export const markdownIt = md

export default renderMarkdown

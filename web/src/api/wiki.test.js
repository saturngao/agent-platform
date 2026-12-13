import { beforeEach, describe, expect, it, vi } from 'vitest'

const { http } = vi.hoisted(() => ({
  http: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    del: vi.fn()
  }
}))

vi.mock('@/utils/request', () => ({ http }))

import {
  addWikiPage,
  addWikiSpace,
  delWikiAttachment,
  delWikiPage,
  delWikiSpace,
  downloadWikiAttachment,
  editWikiPage,
  editWikiSpace,
  getWikiPage,
  getWikiSpace,
  importWikiAstManifest,
  listWikiAstBlocks,
  listWikiAttachments,
  listWikiPages,
  listWikiSpaces,
  moveWikiPage,
  orderWikiPages,
  uploadWikiAttachment,
  wikiPageTree
} from '@/api/wiki'

describe('api/wiki', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  /* ------------------------------ 空间 ------------------------------ */
  it('maps space list query params', () => {
    const params = { pageNum: 1, pageSize: 10, spaceCode: 'PRD', spaceName: '产品', status: 0 }
    listWikiSpaces(params)
    expect(http.get).toHaveBeenCalledWith('/wiki/space/list', params)
  })

  it('maps space detail path', () => {
    getWikiSpace(12)
    expect(http.get).toHaveBeenCalledWith('/wiki/space/12')
  })

  it('maps space create body', () => {
    const data = { spaceCode: 'PRD', spaceName: '产品空间', spaceType: 'PROJECT', description: '说明' }
    addWikiSpace(data)
    expect(http.post).toHaveBeenCalledWith('/wiki/space', data)
  })

  it('maps space update body', () => {
    const data = { spaceId: 3, spaceName: '新名称', spaceType: 'PROJECT', description: '说明', status: 1 }
    editWikiSpace(data)
    expect(http.put).toHaveBeenCalledWith('/wiki/space', data)
  })

  it('maps space delete path', () => {
    delWikiSpace(3)
    expect(http.del).toHaveBeenCalledWith('/wiki/space/3')
  })

  /* ------------------------------ 页面 ------------------------------ */
  it('maps page list query params', () => {
    const params = { pageNum: 2, pageSize: 20, spaceId: 5, docType: 'PRD', sourceType: 'MANUAL', title: '需求' }
    listWikiPages(params)
    expect(http.get).toHaveBeenCalledWith('/wiki/page/list', params)
  })

  it('maps page tree query', () => {
    wikiPageTree(5)
    expect(http.get).toHaveBeenCalledWith('/wiki/page/tree', { spaceId: 5 })
  })

  it('maps page detail path', () => {
    getWikiPage(41)
    expect(http.get).toHaveBeenCalledWith('/wiki/page/41')
  })

  it('maps page create body', () => {
    const data = { spaceId: 5, parentId: 0, title: '需求说明', docType: 'PRD', content: '# 标题', sortOrder: 1 }
    addWikiPage(data)
    expect(http.post).toHaveBeenCalledWith('/wiki/page', data)
  })

  it('maps page update body', () => {
    const data = { pageId: 41, title: '需求说明 v2', docType: 'PLAN', content: '正文', parentId: 0, sortOrder: 2 }
    editWikiPage(data)
    expect(http.put).toHaveBeenCalledWith('/wiki/page', data)
  })

  it('maps page move body', () => {
    moveWikiPage({ pageId: 41, parentId: 40 })
    expect(http.put).toHaveBeenCalledWith('/wiki/page/move', { pageId: 41, parentId: 40 })
  })

  it('maps page order body', () => {
    orderWikiPages({ parentId: 0, pageIds: [9, 3, 5] })
    expect(http.put).toHaveBeenCalledWith('/wiki/page/order', { parentId: 0, pageIds: [9, 3, 5] })
  })

  it('maps page delete path', () => {
    delWikiPage(41)
    expect(http.del).toHaveBeenCalledWith('/wiki/page/41')
  })

  /* ------------------------------ 附件 ------------------------------ */
  it('maps attachment upload to multipart form data', () => {
    const file = new File(['hello'], 'spec.pdf', { type: 'application/pdf' })
    uploadWikiAttachment(41, file)

    expect(http.post).toHaveBeenCalledTimes(1)
    const [url, form, config] = http.post.mock.calls[0]
    expect(url).toBe('/wiki/attachment/upload')
    expect(form).toBeInstanceOf(FormData)
    expect(form.get('pageId')).toBe('41')
    expect(form.get('file')).toBe(file)
    expect(config).toMatchObject({ headers: { 'Content-Type': 'multipart/form-data' } })
  })

  it('maps attachment list query', () => {
    listWikiAttachments(41)
    expect(http.get).toHaveBeenCalledWith('/wiki/attachment/list', { pageId: 41 })
  })

  it('maps attachment download as blob', () => {
    downloadWikiAttachment(77)
    expect(http.get).toHaveBeenCalledWith('/wiki/attachment/download/77', undefined, { responseType: 'blob' })
  })

  it('maps attachment delete path', () => {
    delWikiAttachment(77)
    expect(http.del).toHaveBeenCalledWith('/wiki/attachment/77')
  })

  /* ------------------------------ AST ------------------------------ */
  it('maps ast manifest import body', () => {
    const data = {
      repoId: 'agent-platform',
      commitId: 'abc123',
      blocks: [
        {
          relPath: 'server/src/Main.java',
          lang: 'java',
          module: 'server',
          symbol: 'Main',
          symbolKind: 'class',
          classSignature: 'public class Main',
          structuralId: 's-1',
          startLine: 1,
          endLine: 20,
          content: 'public class Main {}',
          contentHash: 'h1'
        }
      ]
    }
    importWikiAstManifest(data)
    expect(http.post).toHaveBeenCalledWith('/wiki/ast/import', data)
  })

  it('maps ast block list query params', () => {
    listWikiAstBlocks({ pageId: 41, status: 'ACTIVE' })
    expect(http.get).toHaveBeenCalledWith('/wiki/ast/block/list', { pageId: 41, status: 'ACTIVE' })
  })
})

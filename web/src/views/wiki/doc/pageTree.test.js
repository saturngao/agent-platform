import { describe, expect, it } from 'vitest'
import { buildPageTree, findSiblingDuplicate } from '@/views/wiki/doc/pageTree'

describe('views/wiki/doc/pageTree', () => {
  describe('buildPageTree', () => {
    it('treats parentId 0 / null / undefined as roots', () => {
      const tree = buildPageTree([
        { pageId: 1, parentId: 0, title: '根A', sortOrder: 1 },
        { pageId: 2, parentId: null, title: '根B', sortOrder: 2 },
        { pageId: 3, title: '根C', sortOrder: 3 }
      ])

      expect(tree.map((n) => n.pageId)).toEqual([1, 2, 3])
      expect(tree.every((n) => n.children === undefined)).toBe(true)
    })

    it('nests children under their parent and sorts siblings by sortOrder', () => {
      const tree = buildPageTree([
        { pageId: 10, parentId: 0, title: '根', sortOrder: 1 },
        { pageId: 12, parentId: 10, title: '子2', sortOrder: 2 },
        { pageId: 11, parentId: 10, title: '子1', sortOrder: 1 },
        { pageId: 13, parentId: 11, title: '孙', sortOrder: 1 }
      ])

      expect(tree).toHaveLength(1)
      expect(tree[0].children.map((n) => n.pageId)).toEqual([11, 12])
      expect(tree[0].children[0].children.map((n) => n.pageId)).toEqual([13])
      expect(tree[0].children[1].children).toBeUndefined()
    })

    it('falls back to pageId when sortOrder ties or is missing', () => {
      const tree = buildPageTree([
        { pageId: 5, parentId: 0, title: 'B' },
        { pageId: 4, parentId: 0, title: 'A', sortOrder: 0 },
        { pageId: 6, parentId: 0, title: 'C', sortOrder: 0 }
      ])

      expect(tree.map((n) => n.pageId)).toEqual([4, 5, 6])
    })

    it('keeps pages whose parent is absent from the list as roots', () => {
      const tree = buildPageTree([
        { pageId: 1, parentId: 0, title: '根', sortOrder: 1 },
        { pageId: 2, parentId: 999, title: '孤儿', sortOrder: 2 }
      ])

      expect(tree.map((n) => n.pageId)).toEqual([1, 2])
    })

    it('does not mutate the input list and returns [] for non-arrays', () => {
      const pages = [{ pageId: 1, parentId: 0, title: '根', sortOrder: 1 }]
      buildPageTree(pages)
      expect(pages[0]).toEqual({ pageId: 1, parentId: 0, title: '根', sortOrder: 1 })
      expect(buildPageTree(undefined)).toEqual([])
      expect(buildPageTree(null)).toEqual([])
    })

    it('does not loop forever on a cyclic parent chain', () => {
      const tree = buildPageTree([
        { pageId: 1, parentId: 2, title: 'A', sortOrder: 1 },
        { pageId: 2, parentId: 1, title: 'B', sortOrder: 2 }
      ])

      expect(tree.map((n) => n.pageId)).toEqual([1, 2])
    })
  })

  describe('findSiblingDuplicate', () => {
    const pages = [
      { pageId: 1, parentId: 0, title: '需求说明' },
      { pageId: 2, parentId: 0, title: '会议纪要' },
      { pageId: 3, parentId: 1, title: '需求说明' }
    ]

    it('finds a same-title page under the same parent', () => {
      expect(findSiblingDuplicate(pages, { parentId: 0, title: '需求说明' })).toEqual(pages[0])
    })

    it('ignores titles under a different parent', () => {
      expect(findSiblingDuplicate(pages, { parentId: 2, title: '需求说明' })).toBeNull()
    })

    it('ignores the page being edited', () => {
      expect(findSiblingDuplicate(pages, { parentId: 0, title: '需求说明', excludePageId: 1 })).toBeNull()
    })

    it('trims surrounding whitespace before comparing', () => {
      expect(findSiblingDuplicate(pages, { parentId: 0, title: '  需求说明  ' })).toEqual(pages[0])
    })

    it('returns null for empty title or non-array input', () => {
      expect(findSiblingDuplicate(pages, { parentId: 0, title: '   ' })).toBeNull()
      expect(findSiblingDuplicate(undefined, { parentId: 0, title: '需求说明' })).toBeNull()
    })

    it('treats 0 and null parentId as the same root level', () => {
      expect(findSiblingDuplicate(pages, { parentId: null, title: '需求说明' })).toEqual(pages[0])
    })
  })
})

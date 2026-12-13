import { describe, expect, it, vi } from 'vitest'

vi.mock('element-plus', () => ({ ElMessage: { error: vi.fn() } }))
vi.mock('@/utils/request', () => ({ rawAxios: vi.fn() }))

import {
  buildTree,
  deepClone,
  formatDate,
  parseTime,
  resetObject,
  uuid
} from '@/utils/index'

describe('utils/index', () => {
  describe('buildTree', () => {
    it('builds nested tree from flat list', () => {
      const tree = buildTree([
        { id: 1, name: 'root', parentId: null },
        { id: 2, name: 'child', parentId: 1 },
        { id: 3, name: 'leaf', parentId: 2 }
      ])

      expect(tree).toHaveLength(1)
      expect(tree[0].name).toBe('root')
      expect(tree[0].children[0].name).toBe('child')
      expect(tree[0].children[0].children[0].name).toBe('leaf')
      expect(tree[0].children[0].children[0]).not.toHaveProperty('children')
    })

    it('supports custom keys', () => {
      const tree = buildTree(
        [
          { code: 'a', parentCode: null },
          { code: 'b', parentCode: 'a' }
        ],
        { idKey: 'code', parentKey: 'parentCode' }
      )

      expect(tree[0].code).toBe('a')
      expect(tree[0].children[0].code).toBe('b')
    })
  })

  describe('deepClone', () => {
    it('clones nested arrays and objects without sharing references', () => {
      const source = { a: { b: [1, { c: 2 }] }, date: new Date('2026-01-01T00:00:00Z') }
      const clone = deepClone(source)

      expect(clone).toEqual(source)
      expect(clone).not.toBe(source)
      expect(clone.a.b).not.toBe(source.a.b)
      expect(clone.a.b[1]).not.toBe(source.a.b[1])
      expect(clone.date).not.toBe(source.date)
      expect(clone.date.getTime()).toBe(source.date.getTime())
    })

    it('returns primitives unchanged', () => {
      expect(deepClone(null)).toBeNull()
      expect(deepClone(42)).toBe(42)
      expect(deepClone('text')).toBe('text')
    })
  })

  describe('parseTime / formatDate', () => {
    it('formats dates with default and custom patterns', () => {
      expect(parseTime('2026-12-09T10:20:30Z', 'YYYY-MM-DD')).toBe('2026-12-09')
      expect(formatDate('2026-12-09T10:20:30Z')).toMatch(/^2026-12-\d{2} \d{2}:\d{2}:\d{2}$/)
    })

    it('returns empty string for empty or invalid input', () => {
      expect(parseTime(null)).toBe('')
      expect(parseTime('')).toBe('')
      expect(parseTime(0)).toBe('')
      expect(parseTime('not-a-date')).toBe('')
    })
  })

  describe('resetObject', () => {
    it('sets each key to the matching source value or undefined', () => {
      const target = { name: 'old', status: 1 }
      resetObject(target, { name: 'new' })

      expect(target).toEqual({ name: 'new', status: undefined })
    })
  })

  describe('uuid', () => {
    it('generates a UUID v4 shaped string', () => {
      vi.spyOn(Math, 'random').mockReturnValue(0.5)

      expect(uuid()).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)

      vi.restoreAllMocks()
    })
  })
})

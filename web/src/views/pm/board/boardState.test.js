import { describe, expect, it } from 'vitest'
import { BOARD_COLUMNS, moveIssue } from '@/views/pm/board/boardState'

describe('pm board state', () => {
  it('exposes four board columns', () => {
    expect(BOARD_COLUMNS.map((column) => column.key)).toEqual([
      'TODO',
      'IN_PROGRESS',
      'IN_REVIEW',
      'DONE'
    ])
  })

  it('moves an issue to every valid column', () => {
    const issues = [{ issueId: 1, status: 'TODO' }]

    expect(moveIssue(issues, 1, 'IN_PROGRESS')[0].status).toBe('IN_PROGRESS')
    expect(moveIssue(issues, 1, 'IN_REVIEW')[0].status).toBe('IN_REVIEW')
    expect(moveIssue(issues, 1, 'DONE')[0].status).toBe('DONE')
    expect(moveIssue(issues, 1, 'TODO')[0].status).toBe('TODO')
  })

  it('rejects unknown target column', () => {
    expect(() => moveIssue([{ issueId: 1, status: 'TODO' }], 1, 'BLOCKED')).toThrow()
  })
})

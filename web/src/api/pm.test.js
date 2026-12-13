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
  completeSprint,
  createLink,
  listIssues,
  listProjects,
  moveIssueStatus,
  reorderBacklog
} from '@/api/pm'

describe('api/pm', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('maps project list params', () => {
    const params = { projectName: '平台' }
    listProjects(params)
    expect(http.get).toHaveBeenCalledWith('/pm/project', params)
  })

  it('maps issue query params', () => {
    const params = { projectId: 1, issueType: 'BUG', status: 'TODO' }
    listIssues(params)
    expect(http.get).toHaveBeenCalledWith('/pm/issue', params)
  })

  it('maps backlog reorder body', () => {
    const data = { projectId: 1, issueIds: [3, 1, 2] }
    reorderBacklog(data)
    expect(http.post).toHaveBeenCalledWith('/pm/issue/backlog/reorder', data)
  })

  it('maps board status move', () => {
    moveIssueStatus(7, 'IN_PROGRESS')
    expect(http.put).toHaveBeenCalledWith('/pm/issue/7/status', null, {
      params: { status: 'IN_PROGRESS' }
    })
  })

  it('maps sprint completion', () => {
    completeSprint(9)
    expect(http.put).toHaveBeenCalledWith('/pm/sprint/9/complete')
  })

  it('maps link creation body', () => {
    const data = { fromIssueId: 1, toIssueId: 2, linkType: 'relates' }
    createLink(data)
    expect(http.post).toHaveBeenCalledWith('/pm/issue/link', data)
  })
})

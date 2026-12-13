import { describe, expect, it } from 'vitest'
import { validateSprintForm } from '@/views/pm/sprint/sprintForm'

describe('pm sprint form', () => {
  it('rejects when no project is selected', () => {
    expect(validateSprintForm({ projectId: null, sprintName: 'Sprint 1' })).toEqual({
      ok: false,
      message: '请先选择项目'
    })
  })

  it('rejects an empty sprint name', () => {
    expect(validateSprintForm({ projectId: 3, sprintName: '' })).toEqual({
      ok: false,
      message: '请填写 Sprint 名称'
    })
  })

  it('rejects a whitespace-only sprint name', () => {
    expect(validateSprintForm({ projectId: 3, sprintName: '   ' })).toEqual({
      ok: false,
      message: '请填写 Sprint 名称'
    })
  })

  it('accepts a selected project with a real name', () => {
    expect(validateSprintForm({ projectId: 3, sprintName: 'Sprint 1' })).toEqual({ ok: true })
  })
})

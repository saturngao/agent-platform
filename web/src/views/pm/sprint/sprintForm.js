/**
 * Sprint 表单本地校验（纯函数，便于单测）
 *
 * @param {{ projectId?: number|null, sprintName?: string }} form
 * @returns {{ ok: true } | { ok: false, message: string }}
 */
export function validateSprintForm({ projectId, sprintName } = {}) {
  if (projectId === null || projectId === undefined || projectId === '') {
    return { ok: false, message: '请先选择项目' }
  }
  if (!String(sprintName ?? '').trim()) {
    return { ok: false, message: '请填写 Sprint 名称' }
  }
  return { ok: true }
}

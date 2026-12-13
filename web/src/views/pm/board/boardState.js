export const BOARD_COLUMNS = [
  { key: 'TODO', label: '待办' },
  { key: 'IN_PROGRESS', label: '进行中' },
  { key: 'IN_REVIEW', label: '评审中' },
  { key: 'DONE', label: '已完成' }
]

const COLUMN_KEYS = BOARD_COLUMNS.map((column) => column.key)

export function moveIssue(issues, issueId, targetStatus) {
  if (!COLUMN_KEYS.includes(targetStatus)) {
    throw new Error(`非法看板状态: ${targetStatus}`)
  }
  return (issues || []).map((issue) =>
    issue.issueId === issueId ? { ...issue, status: targetStatus } : issue
  )
}

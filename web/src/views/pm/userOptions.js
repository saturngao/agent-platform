import { listUser } from '@/api/system'

/**
 * 拉取全量用户列表（pageNum/pageSize 传 0 时后端全量返回）。
 * 兼容 PageResult { rows, total } 与裸数组两种返回。
 */
export async function fetchAllUsers() {
  const data = await listUser({ pageNum: 0, pageSize: 0 })
  if (Array.isArray(data)) {
    return data
  }
  return Array.isArray(data?.rows) ? data.rows : []
}

/**
 * userId -> 显示名（nickname 优先，退回 username，最后退回原始 ID 文本）
 */
export function buildUserNicknameResolver(users) {
  const map = new Map(
    (Array.isArray(users) ? users : []).map((user) => [
      user.userId,
      user.nickname || user.username || String(user.userId)
    ])
  )
  return (userId) => {
    if (userId == null || userId === '') return ''
    return map.get(userId) ?? String(userId)
  }
}

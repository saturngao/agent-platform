/**
 * 页面树纯函数：扁平页面列表 -> 树形结构，以及同级同名检测。
 *
 * 约定：
 * - parentId 为 0 / null / undefined 的页面是根节点；
 * - 父页面不在列表中的页面也按根节点处理，避免节点丢失；
 * - 祖先链成环（含自引用）的页面按根节点处理，避免无限递归；
 * - 同级按 sortOrder 升序，sortOrder 相同或缺失时按 pageId 升序；
 * - 不修改入参，节点为浅拷贝，只有存在子节点时才带 children。
 */

/** 把 parentId 归一化为字符串键：0 / null / undefined 都视为根 */
function parentKey(parentId) {
  if (parentId === undefined || parentId === null || parentId === '' || Number(parentId) === 0) {
    return '0'
  }
  return String(parentId)
}

/** 排序比较：sortOrder 升序，其次 pageId 升序 */
function comparePages(a, b) {
  const sa = Number(a.sortOrder) || 0
  const sb = Number(b.sortOrder) || 0
  if (sa !== sb) return sa - sb
  return (Number(a.pageId) || 0) - (Number(b.pageId) || 0)
}

/** 祖先链是否成环（含自引用） */
function hasCycle(node, byId) {
  const visited = new Set([String(node.pageId)])
  let currentKey = parentKey(node.parentId)

  while (currentKey !== '0') {
    if (visited.has(currentKey)) return true
    visited.add(currentKey)
    const parent = byId.get(currentKey)
    if (!parent) return false
    currentKey = parentKey(parent.parentId)
  }
  return false
}

/**
 * 扁平页面列表 -> 树
 * @param {Array<{pageId:number,parentId?:number,sortOrder?:number}>} pages
 * @returns {Array} 根节点数组
 */
export function buildPageTree(pages) {
  if (!Array.isArray(pages)) return []

  const byId = new Map()
  pages.forEach((p) => {
    if (p && p.pageId !== undefined && p.pageId !== null) byId.set(String(p.pageId), p)
  })

  const roots = []
  const childrenMap = new Map()

  pages.forEach((p) => {
    if (!p || p.pageId === undefined || p.pageId === null) return
    const id = String(p.pageId)
    const pid = parentKey(p.parentId)
    const parent = pid === '0' ? null : byId.get(pid)
    const isRoot = !parent || hasCycle(p, byId)

    if (isRoot) {
      roots.push({ ...p })
    } else {
      if (!childrenMap.has(pid)) childrenMap.set(pid, [])
      childrenMap.get(pid).push({ ...p })
    }
  })

  roots.sort(comparePages)

  const attach = (node) => {
    const children = childrenMap.get(String(node.pageId))
    if (!children || children.length === 0) return node
    children.sort(comparePages)
    return { ...node, children: children.map(attach) }
  }

  return roots.map(attach)
}

/**
 * 查找同一父页面下标题相同的有效页面
 * @param {Array} pages 页面列表
 * @param {{parentId?:number|null, title?:string, excludePageId?:number}} options
 * @returns {object|null} 命中的页面，未命中返回 null
 */
export function findSiblingDuplicate(pages, options = {}) {
  if (!Array.isArray(pages)) return null

  const title = String(options?.title ?? '').trim()
  if (!title) return null

  const targetParent = parentKey(options?.parentId)
  const excludeId =
    options?.excludePageId === undefined || options?.excludePageId === null
      ? null
      : String(options.excludePageId)

  return (
    pages.find((p) => {
      if (!p || p.pageId === undefined || p.pageId === null) return false
      if (excludeId !== null && String(p.pageId) === excludeId) return false
      if (parentKey(p.parentId) !== targetParent) return false
      return String(p.title ?? '').trim() === title
    }) || null
  )
}

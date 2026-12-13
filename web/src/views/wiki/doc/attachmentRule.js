/**
 * 附件前端校验纯函数：大小上限 + 扩展名白名单。
 *
 * 上限与白名单均可配置，默认 50MB 与
 * pdf,doc,docx,xls,xlsx,ppt,pptx,md,txt,csv,png,jpg,jpeg,zip。
 * 后端会做同样的校验，这里只是提前拦截，减少无效上传。
 */

export const DEFAULT_MAX_SIZE_BYTES = 50 * 1024 * 1024

export const DEFAULT_ALLOWED_EXTENSIONS = [
  'pdf',
  'doc',
  'docx',
  'xls',
  'xlsx',
  'ppt',
  'pptx',
  'md',
  'txt',
  'csv',
  'png',
  'jpg',
  'jpeg',
  'zip'
]

/** 归一化扩展名集合：去空白、去前导点、转小写、丢弃空项 */
function normalizeExtensions(input) {
  const raw = Array.isArray(input) ? input : String(input ?? '').split(',')
  const seen = []
  raw.forEach((item) => {
    const ext = String(item ?? '')
      .trim()
      .replace(/^\.+/, '')
      .toLowerCase()
    if (ext && !seen.includes(ext)) seen.push(ext)
  })
  return seen
}

/**
 * 构造附件规则
 * @param {{maxSizeBytes?:number, allowedExtensions?:string[]|string}} [options]
 */
export function createAttachmentRule(options = {}) {
  const maxSizeBytes = Number(options?.maxSizeBytes) > 0 ? Number(options.maxSizeBytes) : DEFAULT_MAX_SIZE_BYTES
  const normalized = normalizeExtensions(options?.allowedExtensions)
  const allowedExtensions = normalized.length ? normalized : [...DEFAULT_ALLOWED_EXTENSIONS]

  return {
    maxSizeBytes,
    maxSizeMb: Number((maxSizeBytes / 1024 / 1024).toFixed(2)),
    allowedExtensions,
    /** el-upload 的 accept 属性 */
    accept: allowedExtensions.map((ext) => `.${ext}`).join(',')
  }
}

/**
 * 取文件名扩展名（小写、不含点）；无扩展名返回空串
 * @param {string} fileName
 */
export function getExtension(fileName) {
  const name = String(fileName ?? '').trim()
  if (!name) return ''
  const base = name.split(/[\\/]/).pop() || ''
  const dot = base.lastIndexOf('.')
  if (dot <= 0 || dot === base.length - 1) return ''
  return base.slice(dot + 1).toLowerCase()
}

/**
 * 校验单个附件
 * @param {{name?:string, size?:number}|File} file
 * @param {{maxSizeBytes:number, allowedExtensions:string[], maxSizeMb?:number}} [rule]
 * @returns {{ok:boolean, reason:null|'EMPTY'|'EXTENSION'|'SIZE', message:string}}
 */
export function validateAttachment(file, rule = createAttachmentRule()) {
  if (!file || !file.name) {
    return { ok: false, reason: 'EMPTY', message: '请选择要上传的文件' }
  }

  const name = String(file.name)
  const ext = getExtension(name)
  const allowed = rule?.allowedExtensions || DEFAULT_ALLOWED_EXTENSIONS

  if (!ext || !allowed.includes(ext)) {
    return {
      ok: false,
      reason: 'EXTENSION',
      message: `不支持的文件类型：${name}`
    }
  }

  const size = Number(file.size) || 0
  const maxSizeBytes = Number(rule?.maxSizeBytes) > 0 ? Number(rule.maxSizeBytes) : DEFAULT_MAX_SIZE_BYTES
  if (size > maxSizeBytes) {
    const mb = rule?.maxSizeMb ?? Number((maxSizeBytes / 1024 / 1024).toFixed(2))
    return {
      ok: false,
      reason: 'SIZE',
      message: `${name} 超过 ${mb}MB 上限`
    }
  }

  return { ok: true, reason: null, message: '' }
}

/**
 * 文件大小可读化
 * @param {number} bytes
 */
export function formatFileSize(bytes) {
  const n = Number(bytes)
  if (!Number.isFinite(n) || n < 0) return '-'
  if (n < 1024) return `${Math.round(n)} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  if (n < 1024 * 1024 * 1024) return `${(n / 1024 / 1024).toFixed(1)} MB`
  return `${(n / 1024 / 1024 / 1024).toFixed(1)} GB`
}

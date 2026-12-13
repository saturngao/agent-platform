import { describe, expect, it } from 'vitest'
import {
  DEFAULT_ALLOWED_EXTENSIONS,
  DEFAULT_MAX_SIZE_BYTES,
  createAttachmentRule,
  formatFileSize,
  getExtension,
  validateAttachment
} from '@/views/wiki/doc/attachmentRule'

describe('views/wiki/doc/attachmentRule', () => {
  it('exposes the default 50MB limit and extension whitelist', () => {
    expect(DEFAULT_MAX_SIZE_BYTES).toBe(50 * 1024 * 1024)
    expect(DEFAULT_ALLOWED_EXTENSIONS).toEqual([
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
    ])
  })

  describe('getExtension', () => {
    it('returns the lower-cased extension without the dot', () => {
      expect(getExtension('spec.PDF')).toBe('pdf')
      expect(getExtension('a.b/c/report.final.docx')).toBe('docx')
    })

    it('returns an empty string when there is no extension', () => {
      expect(getExtension('README')).toBe('')
      expect(getExtension('.gitignore')).toBe('')
      expect(getExtension('')).toBe('')
      expect(getExtension(null)).toBe('')
    })
  })

  describe('createAttachmentRule', () => {
    it('normalizes extensions (case, leading dot, blanks)', () => {
      const rule = createAttachmentRule({ allowedExtensions: [' .PDF ', 'Docx', '', 'md'] })
      expect(rule.allowedExtensions).toEqual(['pdf', 'docx', 'md'])
    })

    it('accepts a comma separated string and a custom size limit', () => {
      const rule = createAttachmentRule({ allowedExtensions: 'pdf, md', maxSizeBytes: 2 * 1024 * 1024 })
      expect(rule.allowedExtensions).toEqual(['pdf', 'md'])
      expect(rule.maxSizeBytes).toBe(2 * 1024 * 1024)
      expect(rule.maxSizeMb).toBe(2)
    })

    it('falls back to defaults for missing options', () => {
      const rule = createAttachmentRule()
      expect(rule.maxSizeBytes).toBe(DEFAULT_MAX_SIZE_BYTES)
      expect(rule.allowedExtensions).toEqual(DEFAULT_ALLOWED_EXTENSIONS)
      expect(rule.accept).toContain('.pdf')
    })
  })

  describe('validateAttachment', () => {
    const rule = createAttachmentRule()

    it('accepts a whitelisted file within the size limit', () => {
      const result = validateAttachment({ name: 'spec.pdf', size: 1024 }, rule)
      expect(result.ok).toBe(true)
      expect(result.reason).toBeNull()
    })

    it('accepts a file exactly at the size limit', () => {
      const result = validateAttachment({ name: 'spec.pdf', size: DEFAULT_MAX_SIZE_BYTES }, rule)
      expect(result.ok).toBe(true)
    })

    it('rejects a file over the size limit', () => {
      const result = validateAttachment({ name: 'spec.pdf', size: DEFAULT_MAX_SIZE_BYTES + 1 }, rule)
      expect(result.ok).toBe(false)
      expect(result.reason).toBe('SIZE')
      expect(result.message).toContain('50MB')
    })

    it('rejects an extension outside the whitelist', () => {
      const result = validateAttachment({ name: 'run.exe', size: 10 }, rule)
      expect(result.ok).toBe(false)
      expect(result.reason).toBe('EXTENSION')
      expect(result.message).toContain('run.exe')
    })

    it('rejects a file without an extension', () => {
      const result = validateAttachment({ name: 'README', size: 10 }, rule)
      expect(result.ok).toBe(false)
      expect(result.reason).toBe('EXTENSION')
    })

    it('rejects a missing file', () => {
      const result = validateAttachment(null, rule)
      expect(result.ok).toBe(false)
      expect(result.reason).toBe('EMPTY')
    })

    it('honours a custom rule', () => {
      const custom = createAttachmentRule({ allowedExtensions: ['md'], maxSizeBytes: 10 })
      expect(validateAttachment({ name: 'a.md', size: 10 }, custom).ok).toBe(true)
      expect(validateAttachment({ name: 'a.md', size: 11 }, custom).reason).toBe('SIZE')
      expect(validateAttachment({ name: 'a.pdf', size: 1 }, custom).reason).toBe('EXTENSION')
    })

    it('uses the default rule when none is passed', () => {
      expect(validateAttachment({ name: 'a.pdf', size: 1 }).ok).toBe(true)
    })
  })

  describe('formatFileSize', () => {
    it('formats bytes, KB and MB', () => {
      expect(formatFileSize(512)).toBe('512 B')
      expect(formatFileSize(2048)).toBe('2.0 KB')
      expect(formatFileSize(50 * 1024 * 1024)).toBe('50.0 MB')
    })

    it('returns a dash for invalid input', () => {
      expect(formatFileSize(undefined)).toBe('-')
      expect(formatFileSize(-1)).toBe('-')
    })
  })
})

// @vitest-environment jsdom
import { expect, it } from 'vitest'
import { safeHtml } from '../safeHtml'
it('removes active content while preserving message formatting', () => {
 const result = safeHtml('<p>Hello <strong>world</strong></p><img src="x" onerror="alert(1)"><script>alert(1)</script><a href="javascript:alert(1)">link</a>')
 expect(result).toContain('<strong>world</strong>')
 expect(result).not.toContain('onerror')
 expect(result).not.toContain('<script')
 expect(result).not.toContain('javascript:')
})

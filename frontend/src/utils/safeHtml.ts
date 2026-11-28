import DOMPurify from 'dompurify'
export function safeHtml(html: string | null | undefined): string {
  return DOMPurify.sanitize(html || '', { USE_PROFILES: { html: true }, FORBID_TAGS: ['style', 'form'], FORBID_ATTR: ['style'] })
}

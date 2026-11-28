import { describe, expect, it } from 'vitest'
import { conversationPreference, saveConversationPreference } from '../conversationPreferences'
describe('conversation preferences', () => {
 it('isolates accounts and preserves existing preferences', () => {
  localStorage.setItem('userId', 'test-a')
  saveConversationPreference(5, { pinned: true, draft: 'hello' })
  saveConversationPreference(5, { muted: true })
  expect(conversationPreference(5)).toEqual({ pinned: true, muted: true, draft: 'hello' })
  localStorage.setItem('userId', 'test-b')
  expect(conversationPreference(5).draft).toBeUndefined()
 })
})

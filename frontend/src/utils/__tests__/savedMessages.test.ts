import { expect, it } from 'vitest'
import { loadSavedMessages, saveMessage, savedMessages, setTaskDone, removeSavedMessage } from '../savedMessages'
it('deduplicates saved messages, persists task completion and separates accounts', () => {
 localStorage.clear();localStorage.setItem('userId','a')
 const message = { id: 1, content: 'task' } as any
 saveMessage(message,2,true); saveMessage(message,2,true)
 expect(savedMessages.value).toHaveLength(1)
 const key = savedMessages.value[0].key
 setTaskDone(key,true);loadSavedMessages();expect(savedMessages.value[0].done).toBe(true)
 localStorage.setItem('userId','b');loadSavedMessages();expect(savedMessages.value).toHaveLength(0)
 localStorage.setItem('userId','a');loadSavedMessages();removeSavedMessage(key);expect(savedMessages.value).toHaveLength(0)
})

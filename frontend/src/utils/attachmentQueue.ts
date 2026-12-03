import { computed, onUnmounted, ref, type Ref } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'
import { desktopId } from '@/utils/desktop'

interface QueuedFile {
  id: string
  file: File
  url: string
  image: boolean
  progress: number
  attachmentId?: string
  error?: string
}

export function useAttachmentQueue(conversation: Ref<number | undefined>) {
  const account = localStorage.getItem('userId') || undefined
  const queues = ref<Record<number, QueuedFile[]>>({})
  const transactions = new Map<number, AbortController>()
  const revision = new Map<number, string>()
  const active = ref<number[]>([])
  const items = computed(() => queues.value[conversation.value || 0] || [])
  const busy = computed(() => active.value.includes(conversation.value || 0))
  const dragging = ref(false)
  let leaveDepth = 0

  function add(files: File[], onlyImages = false) {
    const id = conversation.value
    if (!id || busy.value || !files.length) return
    const rows = queues.value[id] ||= []
    revision.delete(id)
    for (const file of files) {
      const image = ['image/jpeg', 'image/png', 'image/gif', 'image/webp'].includes(file.type)
      if (onlyImages && !image) { ElMessage.warning('图片仅支持 PNG、JPEG、GIF 和 WebP'); continue }
      if (!file.size || file.size > (image ? 10 : 50) * 1048576) { ElMessage.warning(file.name + ' 为空或超出大小限制'); continue }
      if (rows.length >= 10) { ElMessage.warning('每条消息最多发送 10 个附件'); break }
      rows.push({ id: desktopId(), file, url: image ? URL.createObjectURL(file) : '', image, progress: 0 })
    }
  }

  function remove(id: string) {
    const target = conversation.value
    if (!target || busy.value) return
    const item = items.value.find(row => row.id === id)
    if (!item) return
    if (item.url) URL.revokeObjectURL(item.url)
    queues.value[target] = items.value.filter(row => row.id !== id)
    revision.delete(target)
  }

  function drag(event: DragEvent) {
    if (!event.dataTransfer?.types.includes('Files')) return
    event.preventDefault()
    if (event.type === 'dragenter') { leaveDepth++; dragging.value = true }
    if (event.type === 'dragleave') { leaveDepth = Math.max(0, leaveDepth - 1); dragging.value = leaveDepth > 0 }
    if (event.type === 'drop') { leaveDepth = 0; dragging.value = false; add(Array.from(event.dataTransfer.files)) }
  }

  async function send(id: number, submit: (ids: string[], messageId: string, signal: AbortSignal) => Promise<unknown>) {
    if (transactions.has(id)) return
    const queue = [...(queues.value[id] || [])]
    if (!queue.length) return
    const controller = new AbortController()
    transactions.set(id, controller)
    active.value = [...active.value, id]
    const messageId = revision.get(id) || desktopId()
    revision.set(id, messageId)
    try {
      const todo = queue.filter(row => !row.attachmentId)
      await Promise.all(Array.from({ length: Math.min(3, todo.length) }, async () => {
        for (let item = todo.shift(); item && !controller.signal.aborted; item = todo.shift()) {
          item.error = undefined
          const form = new FormData()
          form.append('file', item.file)
          form.append('conversationId', String(id))
          form.append('uploadRequestId', item.id)
          form.append('image', String(item.image))
          try {
            const response = await request.post('/desktop/attachments', form, { accountId: account, signal: controller.signal, timeout: 120000,
              silent: true, onUploadProgress: progress => {
                if (progress.total && item) item.progress = Math.min(95, Math.round(progress.loaded * 100 / progress.total))
              } })
            item.attachmentId = response.data.attachmentId
            item.progress = 100
          } catch (error: any) { item.error = error?.msg || '上传失败，可重试'; item.progress = 0 }
        }
      }))
      if (localStorage.getItem('userId') !== account || controller.signal.aborted || queue.some(row => !row.attachmentId)) return
      await submit(queue.map(row => row.attachmentId!), messageId, controller.signal)
      for (const row of queue) if (row.url) URL.revokeObjectURL(row.url)
      delete queues.value[id]
      revision.delete(id)
    } finally {
      transactions.delete(id)
      active.value = active.value.filter(value => value !== id)
    }
  }

  function beforeUnload(event: BeforeUnloadEvent) {
    if (Object.values(queues.value).some(queue => queue.length)) { event.preventDefault(); event.returnValue = '' }
  }
  window.addEventListener('beforeunload', beforeUnload)
  onUnmounted(() => {
    window.removeEventListener('beforeunload', beforeUnload)
    for (const controller of transactions.values()) controller.abort()
    for (const queue of Object.values(queues.value)) for (const file of queue) if (file.url) URL.revokeObjectURL(file.url)
  })

  function cancel() { if (conversation.value) transactions.get(conversation.value)?.abort() }

  return { items, busy, dragging, add, remove, drag, send, cancel }
}

<template>
  <el-dialog v-model="open" title="我的频道申请" width="min(540px, calc(100vw - 24px))" @open="load()">
    <p v-if="failed" role="status">申请加载失败 <el-button link @click="load()">重试</el-button></p>
    <p v-else-if="!items.length && !loading" role="status">暂无频道申请</p>
    <ul v-if="items.length" class="application-list">
      <li v-for="item in items" :key="item.id">
        <div>
          <strong v-if="item.channelName">{{ item.channelName }}</strong>
          <span>{{ statuses[item.status] || item.status }}</span>
          <time :datetime="item.updateTime || item.createTime">{{ formatMessageTime(item.updateTime || item.createTime) }}</time>
        </div>
        <el-button v-if="item.joined" link type="primary" @click="openChannel(item.channelId)">打开频道</el-button>
        <el-button v-else-if="item.status === 'PENDING'" link :loading="withdrawing === item.id" @click="withdraw(item.id)">撤回申请</el-button>
      </li>
    </ul>
    <el-button v-if="cursor" :loading="loading" @click="load(cursor)">加载更多</el-button>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import request from '@/utils/request'
import { formatMessageTime } from '@/utils/messageTime'

interface Application {
  id: number
  channelId: number | null
  channelName: string | null
  status: string
  createTime: string
  updateTime: string | null
  joined: boolean
}

const statuses: Record<string, string> = {
  PENDING: '待处理', AGREED: '已通过', REJECTED: '已拒绝', CANCELLED: '已终止', INVITED: '已通过邀请加入', WITHDRAWN: '已撤回'
}
const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ changed: [] }>()
const router = useRouter()
const items = ref<Application[]>([])
const cursor = ref<string>()
const failed = ref(false)
const loading = ref(false)
const withdrawing = ref<number>()
let sequence = 0

async function load(beforeId?: string) {
  const current = ++sequence
  loading.value = true
  failed.value = false
  try {
    const { data } = await request.get('/channel/applications', { silent: true, params: { beforeId } })
    if (current !== sequence) return
    items.value = beforeId ? items.value.concat(data.items) : data.items
    cursor.value = data.nextCursor || undefined
  } catch {
    if (current === sequence) failed.value = true
  } finally {
    if (current === sequence) loading.value = false
  }
}

async function openChannel(channelId: number | null) {
  if (channelId === null) return
  open.value = false
  await router.push({ name: 'Channels', query: { channel: String(channelId) } })
}

async function withdraw(id: number) {
  if (withdrawing.value) return
  withdrawing.value = id
  try {
    await request.delete(`/channel/applications/${id}`)
    emit('changed')
    await load()
  } catch { await load() }
  finally { withdrawing.value = undefined }
}
</script>

<style scoped>
.application-list { list-style: none; margin: 0 0 12px; padding: 0; max-height: 50vh; overflow: auto; }
.application-list li { display: flex; align-items: center; justify-content: space-between; gap: 8px; padding: 10px 0; border-bottom: 1px solid var(--el-border-color-lighter); }
.application-list li div { display: flex; flex-wrap: wrap; gap: 8px; }
.application-list time { color: var(--el-text-color-secondary); }
</style>

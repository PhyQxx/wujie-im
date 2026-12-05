<template>
  <el-dialog v-model="open" :title="mode === 'metrics' ? '频道运营数据' : '讨论小结'" width="min(620px, 94vw)" append-to-body @open="load">
    <p v-if="error" role="status">加载失败 <el-button link @click="load">重试</el-button></p>
    <template v-if="mode === 'metrics'">
      <el-radio-group v-model="days" aria-label="统计周期" @change="load">
        <el-radio-button :value="7">最近 7 天</el-radio-button>
        <el-radio-button :value="30">最近 30 天</el-radio-button>
      </el-radio-group>
      <dl v-if="metrics" class="metrics">
        <div><dt>新增成员</dt><dd>{{ metrics.joined }}</dd></div>
        <div><dt>退出或被移除</dt><dd>{{ metrics.left }}</dd></div>
        <div><dt>广播已读人次</dt><dd>{{ metrics.broadcastReads }}</dd></div>
        <div><dt>讨论消息</dt><dd>{{ metrics.discussionMessages }}</dd></div>
      </dl>
    </template>
    <template v-else-if="summaryView">
      <p v-if="summaryView.latest"><time :datetime="summaryView.latest.completedAt">{{ new Date(summaryView.latest.completedAt).toLocaleString() }}</time></p>
      <p v-else role="status">暂无可查看的小结</p>
      <template v-if="summaryView.latest">
        <section v-for="(label, key) in sections" :key="key">
          <template v-if="summaryView.latest.summary[key].length">
            <h3>{{ label }}</h3>
            <ul>
              <li v-for="(item, index) in summaryView.latest.summary[key]" :key="index">
                {{ item.text }}
                <el-button v-for="(id, sourceIndex) in item.citations" :key="id" type="primary" link
                  @click="locate(id)">原消息 {{ sourceIndex + 1 }}</el-button>
              </li>
            </ul>
          </template>
        </section>
      </template>
      <p v-if="!summaryView.enabled" role="status">小结生成需要启用 AI 额度并配置小结模型。</p>
      <template v-if="summaryView.canGenerate">
        <p>总结最近 24 小时内最多 100 条可见的文本讨论。成功结果向频道成员展示，额度由发起人承担。</p>
        <el-button type="primary" :loading="generating" @click="generate">生成讨论小结</el-button>
      </template>
    </template>
    <p v-if="loading" role="status">正在加载…</p>
  </el-dialog>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import request from '@/utils/request'
import { desktopId } from '@/utils/desktop'
import wsClient from '@/utils/websocket'

const props = defineProps<{ channelId: number; mode: 'metrics' | 'summary' }>()
const emit = defineEmits<{ locate: [id: string] }>()
const open = defineModel<boolean>({ required: true })
const sections = { points: '要点', decisions: '决定', open: '待跟进' }
type Summary = { id: string; completedAt: string; summary: Record<keyof typeof sections, { text: string; citations: string[] }[]> }
const metrics = ref<{ joined: number; left: number; broadcastReads: number; discussionMessages: number }>()
const summaryView = ref<{ enabled: boolean; canGenerate: boolean; latest: Summary | null }>()
const days = ref(7)
const error = ref(false)
const loading = ref(false)
const generating = ref(false)
let sequence = 0
let requestId: string | undefined

watch(() => props.mode, () => { if (open.value) void load() })

function refreshSummary(data: { channelId?: number | string }) {
  if (open.value && props.mode === 'summary' && Number(data?.channelId) === props.channelId) void load()
}

function refreshVisibility() {
  if (open.value && props.mode === 'summary') void load()
}

wsClient.on('message_recalled', refreshSummary)
wsClient.on('conversation_visibility_changed', refreshVisibility)
onBeforeUnmount(() => {
  wsClient.off('message_recalled', refreshSummary)
  wsClient.off('conversation_visibility_changed', refreshVisibility)
})

async function load() {
  const current = ++sequence
  const mode = props.mode
  const endpoint = `/channel/${props.channelId}/${mode === 'metrics' ? 'metrics' : 'discussion-summary'}`
  loading.value = true
  error.value = false
  try {
    const { data } = await request.get(endpoint, { silent: true, params: mode === 'metrics' ? { days: days.value } : {} })
    if (sequence !== current) return
    if (mode === 'metrics') metrics.value = data
    else summaryView.value = data
  } catch {
    if (sequence === current) error.value = true
  } finally {
    if (sequence === current) loading.value = false
  }
}

async function generate() {
  if (generating.value || !summaryView.value?.canGenerate) return
  generating.value = true
  requestId ||= desktopId()
  try {
    await request.post(`/channel/${props.channelId}/discussion-summary`, { requestId }, { timeout: 120000 })
    requestId = undefined
    if (open.value) await load()
  } catch (error) {
    const failure = error as { code?: unknown; data?: { reason?: string } }
    if (typeof failure.code === 'number' && failure.data?.reason !== 'CHANNEL_SUMMARY_PENDING') requestId = undefined
  }
  finally { generating.value = false }
}

function locate(id: string) {
  open.value = false
  emit('locate', id)
}
</script>

<style scoped>
.metrics { display: grid; grid-template-columns: repeat(auto-fit, minmax(105px, 1fr)); gap: 12px; }
.metrics div { padding: 12px; border: 1px solid var(--el-border-color-light); border-radius: 8px; }
.metrics dt { font-size: 12px; color: var(--el-text-color-secondary); }
.metrics dd { margin: 6px 0 0; font-size: 22px; font-weight: 600; }
</style>

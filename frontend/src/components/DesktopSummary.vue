<template>
  <el-dialog v-model="visible" title="AI 群聊小结" width="min(650px, 94vw)" append-to-body>
    <div class="summary-controls">
      <el-select v-model="hours" aria-label="总结时间范围"><el-option label="最近 24 小时" :value="24" />
        <el-option label="最近 72 小时" :value="72" /><el-option label="按消息条数" :value="0" /></el-select>
      <el-input-number v-model="limit" :min="1" :max="100" aria-label="最多消息条数" />
      <el-button v-if="preview?.canManage && preview.provider" @click="toggle">{{ preview.enabled ? '关闭本群小结' : '开启本群小结' }}</el-button>
    </div>
    <p v-if="error" role="status">小结准备失败 <el-button link @click="load">重试</el-button></p>
    <p v-else-if="!preview && loading" role="status">正在准备消息范围…</p>
    <p v-else-if="preview && !preview.enabled">{{ preview.provider ? '该群尚未开启小结' : '服务端尚未配置小结模型' }}</p>
    <p v-else-if="preview">将把范围内 {{ preview.count }} 条可见文字消息提交给 {{ preview.provider }}。小结先显示给你。</p>
    <template v-if="result">
      <section v-for="section in sections" :key="section.key">
        <h3>{{ section.label }}</h3><p v-if="!result[section.key].length">暂无</p>
        <ul><li v-for="(item, index) in result[section.key]" :key="index">{{ item.text }}
          <el-button v-for="id in item.citations" :key="id" link @click="locate(id)">查看来源 {{ id }}</el-button>
        </li></ul>
      </section>
    </template>
    <template #footer>
      <el-button v-if="result" @click="edit">填入编辑器</el-button>
      <el-button type="primary" :disabled="!preview?.enabled || !preview.count || loading" :loading="generating" @click="generate">确认生成</el-button>
    </template>
  </el-dialog>
</template>
<script setup lang="ts">
import { actionId } from '@/api/growth'
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import request from '@/utils/request'
import { navigateMessage } from '@/utils/desktop'
const props = defineProps<{ modelValue: boolean; conversationId: number }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; edit: [value: string] }>()
const visible = computed({ get: () => props.modelValue, set: value => emit('update:modelValue', value) })
const router = useRouter()
const hours = ref(24)
const limit = ref(100)
const preview = ref<{ enabled: boolean; canManage: boolean; provider?: string; count: number; anchor?: string }>()
type Section = { text: string; citations: string[] }
const sections = [{ key: 'points', label: '讨论要点' }, { key: 'decisions', label: '已确认结论' }, { key: 'open', label: '待确认事项' }] as const
const result = ref<Record<typeof sections[number]['key'], Section[]>>()
const loading = ref(false)
const generating = ref(false)
const error = ref(false)
let version = 0
watch([visible, hours, limit, () => props.conversationId], () => {
  version++; preview.value = undefined; result.value = undefined; generating.value = false
  if (visible.value) void load()
})
async function load() {
  const requestVersion = ++version
  loading.value = true
  error.value = false
  try {
    const response = await request.get('/desktop/summary/' + props.conversationId, { params: { hours: hours.value, limit: limit.value }, silent: true })
    if (requestVersion === version) preview.value = response.data
  } catch { if (requestVersion === version) error.value = true }
  finally { if (requestVersion === version) loading.value = false }
}
async function toggle() {
  await request.put('/desktop/summary/' + props.conversationId, { enabled: !preview.value?.enabled })
  await load()
}
async function generate() {
  const requestVersion = version
  generating.value = true
  try {
    const response = await request.post('/desktop/summary/' + props.conversationId,
      { hours: hours.value, limit: limit.value, anchor: preview.value?.anchor }, { timeout: 90000, headers: { 'Idempotency-Key': actionId() } })
    if (version === requestVersion) result.value = response.data
  } catch { /* 请求层提示 */ }
  finally { if (version === requestVersion) generating.value = false }
}
function locate(id: string) { void navigateMessage(router, props.conversationId, id); visible.value = false }
function edit() {
  if (!result.value) return
  emit('edit', sections.map(section => section.label + '\n' + result.value![section.key].map(item => '- ' + item.text).join('\n')).join('\n\n'))
  visible.value = false
}
</script>
<style scoped>
.summary-controls { display:flex; flex-wrap:wrap; gap:8px }
.summary-controls :deep(.el-select) { width:155px }
section h3 { margin:14px 0 4px }
section li { margin-bottom:5px; overflow-wrap:anywhere }
</style>

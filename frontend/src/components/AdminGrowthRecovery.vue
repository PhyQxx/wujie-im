<template>
  <section class="admin-list">
    <div class="admin-list-toolbar">
      <h3>结算与请求核对</h3>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </div>
    <h4>结果待核对的 AI 请求</h4>
    <el-table class="admin-list-table" :data="unknown" empty-text="暂无待核对请求">
      <el-table-column prop="id" label="请求 ID" />
      <el-table-column prop="userId" label="用户 ID" />
      <el-table-column prop="kind" label="调用场景" />
      <el-table-column label="发送时间" min-width="150"><template #default="{ row }">{{ growthTime(row.dispatchingAt) }}</template></el-table-column>
      <el-table-column label="操作" min-width="180"><template #default="{ row }">
        <el-button link type="primary" @click="review(row.id, true)">确认已发送</el-button>
        <el-button link type="warning" @click="review(row.id, false)">确认未发并退回</el-button>
      </template></el-table-column>
    </el-table>
    <h4>待重试事件</h4>
    <el-table class="admin-list-table" :data="failed" empty-text="暂无失败事件">
      <el-table-column prop="id" label="事件 ID" />
      <el-table-column prop="eventType" label="类型" min-width="190" />
      <el-table-column prop="attempts" label="尝试次数" min-width="90" />
      <el-table-column prop="lastError" label="错误" min-width="150" />
      <el-table-column label="操作"><template #default="{ row }">
        <el-button link type="primary" @click="retry(row.id)">重试</el-button>
      </template></el-table-column>
    </el-table>
  </section>
</template>
<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { growthTime } from '@/api/growth'
import request from '@/utils/request'

const loading = ref(false)
const unknown = ref([])
const failed = ref([])

async function load() {
  loading.value = true
  try {
    const { data } = await request.get('/admin/growth/recovery')
    unknown.value = data.unknownRequests
    failed.value = data.failedEvents
  } catch { /* 请求层展示反馈 */ }
  finally { loading.value = false }
}

async function review(id: string, sent: boolean) {
  try {
    const { value } = await ElMessageBox.prompt('请输入核对依据', sent ? '确认已发送' : '确认未发送并退回额度', {
      inputValidator: value => !!value?.trim() && value.length <= 256 || '请输入 1 至 256 字'
    })
    await request.post(`/admin/growth/ai-requests/${id}/reconcile`, { sent, reason: value })
    ElMessage.success('核对结果已记录')
    await load()
  } catch { /* 关闭弹窗或请求失败 */ }
}

async function retry(id: string) {
  try { await request.post(`/admin/growth/events/${id}/retry`); await load() }
  catch { /* 请求层展示反馈 */ }
}
onMounted(load)
</script>

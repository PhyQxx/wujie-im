<template>
  <section class="admin-list">
    <el-radio-group v-model="view" aria-label="日志类型" class="audit-switch">
      <el-radio-button value="requests">管理接口</el-radio-button>
      <el-radio-button value="channels">频道处置</el-radio-button>
    </el-radio-group>
    <ChannelAudit v-if="view === 'channels'" />
    <template v-else>
      <div class="admin-list-toolbar">
        <p class="admin-list-description">保留最近 1000 条管理接口写操作，不记录密码、密钥或请求正文。</p>
      </div>
      <el-table class="admin-list-table" :data="rows" v-loading="loading" stripe scrollbar-always-on empty-text="暂无操作日志">
        <el-table-column prop="time" label="时间" width="220" />
        <el-table-column prop="actorId" label="操作者" width="90" />
        <el-table-column prop="method" label="方法" width="90" />
        <el-table-column prop="path" label="操作" min-width="180" show-overflow-tooltip />
        <el-table-column prop="code" label="结果码" width="90" />
      </el-table>
      <nav class="admin-list-footer" aria-label="操作日志分页">
        <el-button :disabled="page === 0 || loading" @click="load(page - 1)">上一页</el-button>
        <el-button :disabled="page >= 19 || rows.length < 50 || loading" @click="load(page + 1)">下一页</el-button>
      </nav>
    </template>
  </section>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import request from '@/utils/request'
import ChannelAudit from './ChannelAudit.vue'

const view = ref<'requests' | 'channels'>('requests')
const loading = ref(false)
const page = ref(0)
const rows = ref<any[]>([])

async function load(value: number) {
  loading.value = true
  try {
    const res = await request.get('/admin/audit', { params: { page: value } })
    rows.value = res.data || []
    page.value = value
  } finally {
    loading.value = false
  }
}

onMounted(() => load(0))
</script>

<style scoped>
.audit-switch { margin-bottom: 12px; }
</style>

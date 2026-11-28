<template>
 <el-button @click="open">AI 用量与额度</el-button>
 <el-dialog v-model="visible" title="今日 AI 调用用量" width="850px">
  <p>每日默认 200 次，可通过服务器配置调整。Token 仅统计流式提供商返回的 usage，不代表完整账单。</p>
  <el-form inline><el-form-item label="用户 ID"><el-input-number v-model="userId" :min="1" /></el-form-item><el-form-item label="每日次数"><el-input-number v-model="limit" :min="0" :max="100000" /></el-form-item><el-button :disabled="!userId" :loading="saving" @click="save">保存额度</el-button></el-form>
  <el-table :data="rows" v-loading="loading"><el-table-column v-for="column in columns" :key="column[0]" :prop="column[0]" :label="column[1]" /></el-table>
 </el-dialog>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import request from '@/utils/request'
import { ElMessage } from 'element-plus'
const visible=ref(false),loading=ref(false),saving=ref(false),rows=ref<any[]>([]),userId=ref<number>(),limit=ref(200)
const columns=[['userId','用户'],['requests','调用'],['success','成功'],['failures','失败'],['tokens','Token'],['millis','总耗时毫秒'],['limit','每日额度']]
async function load(){loading.value=true;try{const res=await request.get('/admin/ai-usage');rows.value=res.data||[]}finally{loading.value=false}}
function open(){visible.value=true;load()}
async function save(){saving.value=true;try{await request.put(`/admin/ai-quota/${userId.value}`,{limit:limit.value});ElMessage.success('已保存');await load()}finally{saving.value=false}}
</script>

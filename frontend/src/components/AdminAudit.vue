<template>
 <el-button @click="open">操作日志</el-button>
 <el-dialog v-model="visible" title="管理员操作日志" width="800px">
  <p>保留最近 1000 条管理接口写操作，不记录密码、密钥或请求正文。</p>
  <el-table :data="rows" v-loading="loading"><el-table-column prop="time" label="时间" width="190"/><el-table-column prop="actorId" label="操作者" width="90"/><el-table-column prop="method" label="方法" width="90"/><el-table-column prop="path" label="操作"/><el-table-column prop="code" label="结果码" width="90"/></el-table>
  <template #footer><el-button :disabled="page === 0 || loading" @click="load(page-1)">上一页</el-button><el-button :disabled="rows.length < 50 || loading" @click="load(page+1)">下一页</el-button></template>
 </el-dialog>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import request from '@/utils/request'
const visible=ref(false),loading=ref(false),page=ref(0),rows=ref<any[]>([])
async function load(value:number) { loading.value=true;try { const res=await request.get('/admin/audit',{params:{page:value}});rows.value=res.data||[];page.value=value } finally { loading.value=false } }
function open(){visible.value=true;load(0)}
</script>

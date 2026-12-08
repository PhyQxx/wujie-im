<template>
  <el-table class="admin-list-table" :data="items" empty-text="暂无额度明细">
    <el-table-column prop="createdAt" label="时间（北京时间）" min-width="155">
      <template #default="{ row }">{{ growthTime(row.createdAt) }}</template>
    </el-table-column>
    <el-table-column label="来源" min-width="100">
      <template #default="{ row }">{{ creditNames[row.type] || row.type }}</template>
    </el-table-column>
    <el-table-column label="变动" min-width="90" align="right">
      <template #default="{ row }">{{ row.delta.startsWith('-') ? row.delta : '+' + row.delta }}</template>
    </el-table-column>
    <el-table-column prop="balanceAfter" label="变动后余额" min-width="115" align="right" />
    <el-table-column v-if="admin" prop="actorUserId" label="操作人 ID" min-width="115" />
    <el-table-column v-if="admin" prop="reason" label="原因" min-width="160" show-overflow-tooltip />
  </el-table>
</template>

<script setup lang="ts">
import { creditNames, growthTime, type LedgerEntry } from '@/api/growth'
defineProps<{ items: LedgerEntry[]; admin?: boolean }>()
</script>

<template>
  <div class="saved-messages">
    <p v-if="chatStateWaitingForSync" class="hint" role="status">本机变更等待同步，连接恢复后会重试。</p>
    <div class="saved-filters" role="group" aria-label="筛选收藏待办">
      <button v-for="filter in filters" :key="filter.key" type="button" :aria-pressed="activeFilter === filter.key"
        @click="activeFilter = filter.key">{{ filter.label }}</button>
    </div>
    <div class="saved-list" role="region" aria-label="收藏待办列表">
      <el-empty v-if="!filteredItems.length" :description="emptyText" />
      <article v-for="item in filteredItems" :key="item.key" class="saved-item">
        <el-checkbox v-if="item.todo" :model-value="item.done" @change="setTaskDone(item.key, !!$event)">已完成</el-checkbox>
        <el-tag v-else size="small">收藏</el-tag>
        <p :class="{ completed: item.done }">{{ item.message.content }}</p>
        <small>{{ formatMessageTime(item.message.createTime) }}</small>
        <div class="saved-actions">
          <el-button size="small" @click="openSource(item)">查看来源</el-button>
          <el-button v-if="desktopAvailable && item.todo" size="small" @click="remind(item)">设提醒</el-button>
          <el-button size="small" @click="removeSavedMessage(item.key)">移除</el-button>
        </div>
      </article>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { desktopAvailable, navigateMessage, startReminder } from '@/utils/desktop'
import { chatStateWaitingForSync, savedMessages, syncPersonalChatState, removeSavedMessage,
  setTaskDone, type SavedMessage } from '@/utils/personalChatState'
import { formatMessageTime } from '@/utils/messageTime'

const router = useRouter()
const filters = [{ key: 'all', label: '全部' }, { key: 'favorite', label: '收藏' }, { key: 'todo', label: '待办' }] as const
const activeFilter = ref<typeof filters[number]['key']>('all')
const filteredItems = computed(() => activeFilter.value === 'all'
  ? savedMessages.value
  : savedMessages.value.filter(item => item.todo === (activeFilter.value === 'todo')))
const emptyText = computed(() => ({
  all: '从消息操作栏添加收藏或待办',
  favorite: '暂无收藏',
  todo: '暂无待办'
})[activeFilter.value])

onMounted(() => { void syncPersonalChatState() })

function remind(item: SavedMessage) {
  startReminder(item.conversationId, item.message.id)
}

function openSource(item: SavedMessage) {
  return navigateMessage(router, item.conversationId, item.message.id)
}
</script>

<style scoped>
.saved-filters { display: flex; flex: none; gap: 4px; padding-bottom: 8px; }
.saved-filters button {
  padding: 5px 12px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  cursor: pointer;
}
.saved-filters button:hover { background: var(--surface-2); }
.saved-filters button[aria-pressed='true'] { background: #eef2ff; color: var(--primary); }
.saved-item { border-bottom: 1px solid var(--border); padding: 12px 4px; }
.saved-item:last-child { border-bottom: 0; }
.saved-item p { white-space: pre-wrap; overflow-wrap: anywhere; margin: 6px 0; }
.saved-item small, .hint { color: var(--text-secondary); }
.hint { margin-bottom: 8px; }
.saved-actions { margin-top: 8px; }
.completed { text-decoration: line-through; opacity: 0.6; }
</style>

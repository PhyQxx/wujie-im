<template>
  <el-drawer :model-value="modelValue" title="我的表情" size="min(520px, 100%)" append-to-body @update:model-value="$emit('update:modelValue', $event)">
    <h3>已添加套装</h3>
    <p v-if="error" class="sticker-error" role="alert">{{ error }} <el-button link @click="reload">重试</el-button></p>
    <div v-if="!library?.packs.length" class="sticker-empty">添加商城套装后，即可从聊天表情面板发送。</div>
    <div v-for="(pack,index) in library?.packs" :key="pack.id" class="library-item">
      <button class="library-cover sticker-art" type="button" :disabled="pack.visibility === 'BLOCKED'" :aria-label="'查看'+pack.title" @click="$emit('pack',pack.id)">
        <StickerImage v-if="pack.cover" :path="stickerApi.tileImage(pack.cover.id)" :alt="pack.cover.label" />
      </button>
      <div class="library-title"><strong>{{ pack.title }}</strong><small>{{ stickerStatus[pack.visibility] }}</small></div>
      <el-button size="small" :disabled="busy || index === 0" :aria-label="pack.title+'向前移动'" @click="move(index)">前移</el-button>
      <el-button size="small" :disabled="busy" @click="run(() => stickerApi.removePack(pack.id))">移除</el-button>
    </div>
    <div class="sticker-section"><h3>自用贴纸</h3><el-button v-if="store.availability?.submissions" size="small" @click="edit()">制作贴纸</el-button></div>
    <div v-if="!library?.personal.length" class="sticker-empty">你还没有自用贴纸。</div>
    <div v-for="item in library?.personal" :key="item.id" class="library-item">
      <div class="library-cover sticker-art"><StickerImage :path="stickerApi.tileImage(item.id)" :alt="item.label" /></div>
      <div class="library-title"><strong>{{ item.label }}</strong><small>仅本人可选用</small></div>
      <el-button v-if="store.availability?.submissions" size="small" @click="edit(item)">编辑</el-button>
      <el-button size="small" :disabled="busy" @click="run(() => stickerApi.removePersonal(item.id))">删除</el-button>
    </div>
    <StickerPersonalEditor v-model="editing" :item="active" />
  </el-drawer>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { stickerApi, stickerError, stickerStatus, type StickerTile } from '@/api/sticker'
import { useStickerStore } from '@/stores/sticker'
import StickerImage from './StickerImage.vue'
import StickerPersonalEditor from './StickerPersonalEditor.vue'
const props = defineProps<{modelValue:boolean}>()
defineEmits<{ 'update:modelValue': [boolean]; pack:[number] }>()
const store = useStickerStore()
const library = computed(() => store.library)
const busy = ref(false), error = ref(''), editing = ref(false), active = ref<StickerTile>()
watch(() => props.modelValue, open => { if (open) void reload() })
async function reload() {
  error.value = ''
  try { await store.refresh() } catch(e) { error.value = stickerError(e) }
}
function edit(item?: StickerTile) { active.value = item; editing.value = true }
async function run(task: () => Promise<unknown>) {
  busy.value = true; error.value = ''
  try { await task(); await store.changed() } catch(e) {
    if ((e as {code?: number}).code === 409) await store.refresh(true).catch(() => {})
    error.value = stickerError(e)
  } finally { busy.value = false }
}
function move(index: number) {
  if (!library.value || index < 1) return
  const ids = library.value.packs.map(pack => pack.id)
  ;[ids[index-1],ids[index]] = [ids[index],ids[index-1]]
  const revision = library.value.revision
  void run(() => stickerApi.order(revision,ids))
}
</script>

<style scoped>
.library-item { display:flex; gap:7px; align-items:center; padding:9px 0; border-bottom:1px solid var(--el-border-color-light); }
.library-item .el-button+.el-button { margin-left:0; }
.library-cover { display:block; width:42px; height:42px; flex:0 0 42px; border:0; border-radius:8px; }
button.library-cover:not(:disabled) { cursor:pointer; }
.library-title { display:grid; gap:4px; flex:1; overflow-wrap:anywhere; }
.library-title small { color:var(--text-secondary,#6b7280); }
</style>

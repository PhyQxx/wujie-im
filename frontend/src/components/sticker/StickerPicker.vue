<template>
  <section class="sticker-picker" aria-label="表情面板" @keydown.esc.stop.prevent="$emit('close')">
    <header><strong>表情</strong><div class="sticker-actions">
      <el-button link size="small" @click="$emit('library')">我的表情</el-button>
      <el-button size="small" type="primary" plain @click="$emit('market')">表情商城</el-button>
    </div></header>
    <nav class="picker-tabs" aria-label="表情分组">
      <button type="button" :aria-pressed="tab==='emoji'" @click="select('emoji')">文字表情</button>
      <button type="button" :aria-pressed="tab==='recent'" @click="select('recent')">最近</button>
      <button type="button" :aria-pressed="tab==='personal'" @click="select('personal')">自用</button>
      <button v-for="pack in usable" :key="pack.id" type="button" :aria-label="pack.title" :title="pack.title"
        :aria-pressed="tab===pack.id" @click="select(pack.id)">
        <StickerImage v-if="pack.cover" :path="stickerApi.tileImage(pack.cover.id)" :alt="pack.cover.label" />
        <span v-else>{{ pack.title }}</span>
      </button>
    </nav>
    <div v-if="tab==='emoji'" class="picker-body emoji-zone">
      <button v-for="(emoji,index) in emojis" :key="index" type="button" @click="$emit('emoji',emoji)">{{ emoji }}</button>
    </div>
    <div v-else class="picker-body">
      <div class="sticker-section">
        <h3>{{ tab==='personal' ? '自用贴纸' : tab==='recent' ? '最近使用' : selectedPack?.title }}</h3>
        <el-button v-if="tab==='personal' && store.availability?.submissions" size="small" @click="$emit('personal')">制作贴纸</el-button>
      </div>
      <el-input v-model="search" clearable aria-label="搜索当前贴纸" placeholder="搜索当前贴纸" size="small" />
      <p v-if="error" class="sticker-error" role="alert">{{ error }} <el-button link @click="refresh">重试</el-button></p>
      <div v-if="filtered.length" class="sticker-tile-grid">
        <button v-for="item in filtered" :key="item.id" class="sticker-tile" type="button" :title="item.label"
          :aria-label="'发送贴纸 · '+item.label" :disabled="store.availability?.sending===false" @click="$emit('sticker',item)">
          <StickerImage :path="stickerApi.tileImage(item.id)" :alt="item.label" /><small>{{ item.label }}</small>
        </button>
      </div>
      <p v-else-if="!error" class="sticker-empty">{{ loading ? '正在加载…' : search ? '未找到符合条件的贴纸。' : '这里还没有贴纸。' }}</p>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { stickerApi, stickerError, type StickerTile } from '@/api/sticker'
import { useStickerStore } from '@/stores/sticker'
import StickerImage from './StickerImage.vue'
type Tab = 'emoji' | 'personal' | 'recent' | number
const props=defineProps<{emojis:string[]; open:boolean; initial?:Tab}>()
defineEmits<{emoji:[string];sticker:[StickerTile]; close:[]; library:[]; market:[]; personal:[]}>()
const store=useStickerStore(), tab=ref<Tab>('emoji'), search=ref(''), loading=ref(false), error=ref('')
const usable=computed(()=>store.library?.packs.filter(pack=>pack.visibility!=='BLOCKED') || [])
const selectedPack=computed(()=>usable.value.find(pack=>pack.id===tab.value))
const filtered=computed(()=>(tab.value==='recent'?store.library?.recent:tab.value==='personal'?store.library?.personal:selectedPack.value?.items)
  ?.filter(item=>item.label.toLowerCase().includes(search.value.trim().toLowerCase())) || [])
let timer:ReturnType<typeof setInterval> | undefined
function select(value:Tab) { tab.value=value; search.value='' }
watch(()=>props.initial,value=>{if(value!==undefined)select(value)})
watch(()=>props.open,open=>{
  if (timer) clearInterval(timer)
  if (open) {
    if (props.initial!==undefined) select(props.initial)
    void refresh()
    timer=setInterval(()=>{if(!document.hidden)void refresh()},15000)
  }
},{immediate:true})
watch(usable,items=>{if(typeof tab.value==='number' && store.library && !items.some(i=>i.id===tab.value))select('recent')})
onUnmounted(()=>{if(timer)clearInterval(timer)})
async function refresh() {
  if (loading.value) return
  loading.value=true; error.value=''
  try { await store.refresh() } catch(e) {error.value=stickerError(e)} finally {loading.value=false}
}
</script>

<style scoped>
.sticker-picker { display:flex;flex-direction:column;max-height:min(370px,55dvh); }
header,.picker-tabs { display:flex;align-items:center;gap:5px;padding:5px 6px; }
header { justify-content:space-between; border-bottom:1px solid var(--el-border-color-light); }
.picker-tabs { overflow:auto; border-bottom:1px solid var(--el-border-color-light); }
.picker-tabs button,.emoji-zone button { border:0; background:var(--el-fill-color-light); color:var(--el-text-color-primary); border-radius:7px; cursor:pointer; }
.picker-tabs button { min-height:32px; padding:4px 6px; white-space:nowrap; }
.picker-tabs button[aria-pressed="true"],.picker-tabs button:hover,.emoji-zone button:hover { background:var(--el-color-primary-light-9);color:var(--el-color-primary); }
.picker-tabs .sticker-image { width:24px;height:24px; }
.picker-body { overflow:auto;padding:5px 6px; }
.picker-body .sticker-section { margin:2px 0 7px; }
.sticker-section h3 { font-size:14px; }
.sticker-tile-grid { grid-template-columns:repeat(6,minmax(0,1fr));margin-top:8px; }
.sticker-tile { padding:4px; }
.sticker-tile small { font-size:10px; }
.emoji-zone { display:grid;grid-template-columns:repeat(8,minmax(0,1fr));gap:4px; }
.emoji-zone button { font-size:19px;min-height:30px; }
</style>

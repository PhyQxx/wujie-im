<template>
  <div class="chat-sticker-message">
    <template v-if="persisted">
      <button v-if="pack" type="button" class="chat-sticker-button" :aria-label="'查看贴纸来源 · '+label" @click="openPack">
        <StickerImage :path="path" :alt="label" live show-error />
      </button>
      <StickerImage v-else class="chat-sticker-image" :path="path" :alt="label" live show-error />
      <div class="chat-sticker-controls">
        <small v-if="!pack && !merged">个人贴纸</small>
        <el-button link size="small" @click="report=true">举报贴纸</el-button>
      </div>
      <StickerReportDialog v-model="report" :conversation="conversation" :message="Number(message.id)" :ordinal="ordinal" />
    </template>
    <span v-else class="sticker-muted">{{ message.content }}</span>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import type { Message } from '@/types'
import { parseMessageMeta } from '@/utils/desktop'
import { stickerApi } from '@/api/sticker'
import StickerImage from './StickerImage.vue'
import StickerReportDialog from './StickerReportDialog.vue'
const props=defineProps<{message:Message; conversation:number; ordinal?:number; merged?:boolean; text?:string; packId?:number}>()
const router=useRouter(), report=ref(false)
const label=computed(()=>(props.text||props.message.content).replace(/^\[贴纸\]\s*/, ''))
const pack=computed(()=>props.packId || (!props.merged ? Number(parseMessageMeta(props.message.meta).stickerPackId) : undefined))
const persisted=computed(()=>Number.isSafeInteger(Number(props.message.id)) && Number(props.message.id)>0 && props.conversation>0)
const path=computed(()=>stickerApi.chatImage(props.conversation,Number(props.message.id),props.ordinal))
function openPack() {void router.push({name:'StickerMarket',query:{pack:String(pack.value),from:String(props.conversation)}})}
</script>

<style scoped>
.chat-sticker-button { display:block; padding:0; border:1px solid transparent; background:none; cursor:pointer; border-radius:10px; width:115px; height:115px; }
.chat-sticker-button:hover { border-color:var(--el-color-primary-light-5); background:var(--el-color-primary-light-9); }
.chat-sticker-image { display:block; width:115px; height:115px; }
.chat-sticker-controls { display:flex;align-items:center;gap:7px; color:var(--text-secondary,#6b7280); }
.chat-sticker-controls button { opacity:.85; }
</style>

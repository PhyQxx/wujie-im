<template>
  <el-dialog :model-value="modelValue" :title="item ? '编辑自用贴纸' : '制作自用贴纸'" width="min(480px, 94vw)" append-to-body
    :close-on-click-modal="false" @update:model-value="$emit('update:modelValue', $event)">
    <div class="personal-preview" :class="{ 'sticker-preview-dark': dark }">
      <img v-if="localUrl" :class="{ fill: crop }" :src="localUrl" alt="自用贴纸预览" />
      <StickerImage v-else-if="item" :path="stickerApi.tileImage(item.id,false)" :alt="item.label" />
      <span v-else class="sticker-muted">选择图片预览贴纸</span>
      <strong v-if="caption && localUrl">{{ caption }}</strong>
      <el-button size="small" class="background-toggle" @click="dark = !dark">{{ dark ? '浅色背景' : '深色背景' }}</el-button>
    </div>
    <div class="sticker-actions personal-upload">
      <input ref="fileInput" type="file" aria-label="选择贴纸图片" accept="image/png,image/jpeg,image/webp" hidden @change="choose" />
      <el-button @click="fileInput?.click()">{{ localUrl || item ? '更换图片' : '选择图片' }}</el-button>
      <small class="sticker-muted">PNG / JPG / 静态 WebP · ≤ 2 MiB</small>
    </div>
    <el-form label-position="top" @submit.prevent>
      <el-form-item label="贴纸名称"><el-input v-model="name" aria-label="贴纸名称" maxlength="16" /></el-form-item>
      <template v-if="localUrl">
        <el-form-item label="叠加文字"><el-input v-model="caption" aria-label="叠加文字" maxlength="12" placeholder="可选" /></el-form-item>
        <el-form-item label="裁切方式">
          <el-radio-group v-model="crop">
            <el-radio-button :label="false">适配画布</el-radio-button>
            <el-radio-button :label="true">裁切填满</el-radio-button>
          </el-radio-group>
        </el-form-item>
      </template>
    </el-form>
    <p v-if="error" class="sticker-error" role="alert">{{ error }}</p>
    <template #footer>
      <el-button @click="$emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="busy" @click="save">保存到我的贴纸</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { onUnmounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { stickerApi, stickerError, type StickerTile } from '@/api/sticker'
import { useStickerStore } from '@/stores/sticker'
import StickerImage from './StickerImage.vue'

const props = defineProps<{ modelValue: boolean; item?: StickerTile }>()
const emit = defineEmits<{ 'update:modelValue': [boolean]; saved: [StickerTile] }>()
const store = useStickerStore()
const fileInput = ref<HTMLInputElement>()
const localUrl = ref(''), name = ref(''), caption = ref(''), crop = ref(false), dark = ref(false), error = ref(''), busy = ref(false)
let original: File | undefined
function clear() {
  if (localUrl.value) URL.revokeObjectURL(localUrl.value)
  localUrl.value = ''; original = undefined
}
watch(() => props.modelValue, open => {
  clear()
  if (open) {
    name.value = props.item?.label || ''; caption.value = ''; crop.value = false; dark.value = false; error.value = ''
  }
})
onUnmounted(clear)

function choose(event: Event) {
  const input = event.currentTarget as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (!['image/png','image/jpeg','image/webp'].includes(file.type) || file.size > 2 * 1024 * 1024) {
    error.value = '请选择 2 MiB 以内的 PNG、JPEG 或静态 WebP。'; return
  }
  clear()
  original = file; localUrl.value = URL.createObjectURL(file); error.value = ''
  if (!name.value) name.value = Array.from(file.name.replace(/\.[^.]+$/, '')).slice(0,16).join('')
}
async function transform(file: File, url: string): Promise<Blob> {
  if (!crop.value && !caption.value.trim()) return file
  const picture = new Image()
  picture.src = url
  await picture.decode()
  if ([picture.naturalWidth,picture.naturalHeight].some(n => n < 128 || n > 4096)) throw { msg: '图片两边需为 128–4096 px' }
  // The original is validated server-side when no edits are requested.
  const bytes = new Uint8Array(await file.arrayBuffer())
  const view = new DataView(bytes.buffer)
  const isPNG = file.type === 'image/png'
  if (isPNG || file.type === 'image/webp') {
    for (let offset = isPNG ? 8 : 12; offset + (isPNG ? 12 : 8) <= bytes.length;) {
      const start = offset + (isPNG ? 4 : 0)
      const tag = String.fromCharCode(...bytes.subarray(start,start + 4))
      const length = view.getUint32(offset + (isPNG ? 0 : 4), !isPNG)
      if (['acTL','ANIM','ANMF'].includes(tag) || tag === 'VP8X' && length > 0 && (bytes[offset + 8] & 2)) throw { msg: '请选择静态图片' }
      offset += length + (isPNG ? 12 : 8 + (length % 2))
    }
  }
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = 512
  const ctx = canvas.getContext('2d')
  if (!ctx) throw { msg: '浏览器无法处理此图片' }
  const resize = crop.value ? Math.min : Math.max
  const scale = 512 / resize(picture.naturalWidth,picture.naturalHeight)
  const width = picture.naturalWidth * scale, height = picture.naturalHeight * scale
  ctx.drawImage(picture,(512-width)/2,(512-height)/2,width,height)
  if (caption.value.trim()) {
    ctx.font = 'bold 40px sans-serif'; ctx.textAlign = 'center'; ctx.lineJoin = 'round'; ctx.lineWidth = 8
    ctx.fillStyle = 'white'; ctx.strokeStyle = '#272238'
    ctx.strokeText(caption.value.trim(),256,455,464); ctx.fillText(caption.value.trim(),256,455,464)
  }
  return new Promise((resolve,reject) => canvas.toBlob(blob => blob ? resolve(blob) : reject({ msg:'图片处理失败' }), 'image/png'))
}
async function save() {
  if (busy.value) return
  if (!name.value.trim() || (!original && !props.item)) { error.value = '请选择图片，并为贴纸命名。'; return }
  busy.value = true; error.value = ''
  try {
    const asset = original ? await stickerApi.upload(await transform(original,localUrl.value), original.name)
      : await stickerApi.personalSource(props.item!.id)
    const item = await stickerApi.personal(asset.id,name.value.trim(),props.item?.id)
    await store.changed().catch(() => {})
    ElMessage.success('已保存到我的贴纸')
    emit('saved',item)
    emit('update:modelValue',false)
  } catch (e) { error.value = stickerError(e) } finally { busy.value = false }
}
</script>

<style scoped>
.personal-preview { height:193px; position:relative; display:grid; place-items:center; border-radius:14px; background:#eee9fe; overflow:hidden; }
.personal-preview img,.personal-preview .sticker-image { width:165px; height:165px; object-fit:contain; }
.personal-preview img.fill { object-fit:cover; }
.personal-preview strong { position:absolute; bottom:23px; color:white; text-shadow:0 1px 4px #191537,0 0 5px #191537; }
.background-toggle { position:absolute; right:8px; top:8px; }
.personal-upload { margin:12px 0; }
</style>

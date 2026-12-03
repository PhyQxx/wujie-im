<template>
  <main class="sticker-page" aria-labelledby="studio-title">
    <div class="sticker-content">
      <header class="sticker-heading">
        <div><h1 id="studio-title">{{ work ? work.version.title || '编辑表情套装' : '创作台' }}</h1>
          <p v-if="work">版本 {{ work.version.number }} · {{ status }}</p>
          <p v-else>制作自用贴纸，或整理成套作品投稿到表情商城。</p>
        </div>
        <div class="sticker-actions">
          <template v-if="work">
            <el-button @click="router.push({ name: 'StickerStudio' })">返回作品</el-button>
            <el-button @click="preview = true">商城预览</el-button>
            <el-button v-if="editable" type="primary" :loading="busy" :disabled="uploading" @click="transition('submit')">提交审核</el-button>
            <el-button v-else-if="work.version.state === 'PENDING'" :loading="busy" @click="transition('withdraw')">撤回投稿</el-button>
            <el-button v-else-if="canRevise" type="primary" :loading="busy" @click="transition('revise')">新建修订版</el-button>
          </template>
          <el-button v-else-if="store.availability?.submissions" type="primary" :loading="busy" @click="create">新建套装</el-button>
        </div>
      </header>
      <p v-if="error" class="sticker-error" role="alert">{{ error }} <el-button v-if="loadFailed" link @click="load">重试</el-button>
        <template v-else-if="editable && dirty"><el-button link @click="flush">重试保存</el-button>
          <el-button link @click="load">重新读取已保存版本</el-button></template></p>
      <p v-if="loading" class="sticker-empty" role="status">正在加载作品…</p>
      <template v-else-if="work && draft">
        <div v-if="work.version.note" class="work-review" role="status"><strong>审核意见</strong><p>{{ work.version.note }}</p></div>
        <div class="editor-grid">
          <section class="sticker-paper">
            <div class="sticker-section editor-heading"><div><h2>贴纸素材</h2><small class="sticker-muted">8–24 张 · PNG / JPG / 静态 WebP · 每张 ≤ 2 MiB</small></div>
              <el-tag>{{ draft.items.length }} / 24</el-tag></div>
            <div v-if="editable" class="asset-drop" :class="{ dragging }" @dragover.prevent="dragging=true" @dragleave.self="dragging=false"
              @drop.prevent="dropFiles">
              <strong>拖拽图片到这里</strong>
              <div class="sticker-actions">
                <input ref="imageInput" type="file" aria-label="上传套装贴纸" accept="image/png,image/jpeg,image/webp" multiple hidden @change="chooseFiles" />
                <el-button size="small" :loading="uploading" :disabled="draft.items.length>=24" @click="imageInput?.click()">选择图片</el-button>
                <el-button size="small" :disabled="uploading || draft.items.length>=24" @click="openPersonal">选择自用贴纸</el-button>
              </div>
              <small v-if="uploading" role="status">正在上传 {{ uploadProgress }}</small>
              <p v-if="assetError" class="sticker-error" role="alert">{{ assetError }}</p>
            </div>
            <div v-if="!draft.items.length" class="sticker-empty">尚无贴纸素材。</div>
            <div class="sticker-tile-grid editor-assets">
              <article v-for="(item,index) in draft.items" :key="item.assetId + ':' + index" class="editor-tile"
                @dragover.prevent @drop.stop.prevent="dropOrder(index)">
                <span class="asset-preview sticker-art" :draggable="editable" @dragstart="dragOrder($event,index)" @dragend="sortStart=-1">
                  <StickerImage :path="assetPath(item.assetId)" :alt="item.label || '贴纸 '+(index+1)" />
                  <el-tag v-if="index===draft.coverPosition" size="small">封面</el-tag>
                </span>
                <el-input v-model="item.label" size="small" :aria-label="'贴纸 '+(index+1)+' 名称'" maxlength="16" :disabled="!editable" />
                <div v-if="editable" class="sticker-actions tile-actions">
                  <el-button link size="small" :disabled="index===0" :aria-label="'向前移动贴纸 '+(index+1)" @click="move(index,index-1)">前移</el-button>
                  <el-button link size="small" :disabled="index===draft.coverPosition" @click="draft.coverPosition=index">设封面</el-button>
                  <el-button link size="small" type="danger" @click="remove(index)">删除</el-button>
                </div>
              </article>
            </div>
          </section>
          <section class="sticker-paper">
            <div class="sticker-section editor-heading"><h2>套装信息</h2><small v-if="editable" role="status">{{ saving ? '正在保存…' : dirty ? '等待保存' : '草稿已保存' }}</small></div>
            <el-form label-position="top" :disabled="!editable" @submit.prevent>
              <el-form-item label="套装名称"><el-input v-model="draft.title" aria-label="套装名称" maxlength="24" show-word-limit /></el-form-item>
              <el-form-item label="作品介绍"><el-input v-model="draft.description" aria-label="作品介绍" type="textarea" maxlength="120" show-word-limit /></el-form-item>
              <el-form-item label="商城分类">
                <select v-model="draft.category" aria-label="商城分类" class="studio-select" :disabled="!editable">
                  <option v-for="c in stickerCategories" :key="c[0]" :value="c[0]">{{ c[1] }}</option>
                </select>
              </el-form-item>
              <el-form-item label="作者署名"><el-input v-model="draft.author" aria-label="作者署名" maxlength="24" /></el-form-item>
              <el-form-item label="权利类型">
                <select v-model="draft.rightsKind" aria-label="权利类型" class="studio-select" :disabled="!editable">
                  <option value="ORIGINAL">本人原创</option><option value="LICENSED">取得授权</option><option value="OPEN_SOURCE">开源许可</option>
                </select>
              </el-form-item>
              <el-form-item v-if="draft.rightsKind!=='ORIGINAL'" label="来源与许可">
                <el-input v-model="draft.license" aria-label="来源与许可" type="textarea" maxlength="300" show-word-limit />
              </el-form-item>
              <el-form-item v-if="draft.rightsKind==='LICENSED'" label="授权凭证">
                <input ref="proofInput" type="file" aria-label="上传授权凭证" accept="image/png,image/jpeg,image/webp" hidden @change="chooseProof" />
                <el-button :loading="uploading" @click="proofInput?.click()">{{ draft.proofAssetId ? '替换授权图片' : '上传授权图片' }}</el-button>
                <StickerImage v-if="draft.proofAssetId" class="proof-thumbnail" :path="stickerApi.image(draft.proofAssetId,true)" alt="授权凭证预览" />
              </el-form-item>
              <el-checkbox v-model="draft.rights">我拥有原创权利或已取得公开传播授权。</el-checkbox>
            </el-form>
          </section>
        </div>
      </template>
      <template v-else-if="!loading && !loadFailed">
        <section v-if="store.availability?.submissions" class="sticker-paper studio-start">
          <div><h2>自用贴纸</h2><p class="sticker-muted">选张图片，裁切或添上文字，保存后可以直接发送。</p></div>
          <el-button @click="personalEditor = true">制作自用贴纸</el-button>
        </section>
        <div class="sticker-section"><h2>我的作品</h2><router-link :to="{ name: 'StickerMarket' }">表情商城</router-link></div>
        <div v-if="!works.length" class="sticker-empty">你还没有作品。</div>
        <div class="work-grid">
          <article v-for="item in works" :key="item.pack.id" class="sticker-paper work-row">
            <el-tag :type="item.version.state==='CHANGES'?'warning':'info'">{{ formatStatus(item) }}</el-tag>
            <h3>{{ item.version.title || '未命名作品' }}</h3>
            <p v-if="item.version.note" class="sticker-muted">{{ item.version.note }}</p>
            <el-button size="small" @click="router.push({ name: 'StickerStudio', params: { id: item.pack.id } })">{{ item.version.state==='DRAFT' ? '继续编辑' : '查看作品' }}</el-button>
          </article>
        </div>
        <el-button v-if="more" @click="loadMore">加载更多</el-button>
      </template>
    </div>
    <StickerPersonalEditor v-model="personalEditor" />
    <el-dialog v-model="personalPicker" title="选择自用贴纸" width="min(510px,94vw)" append-to-body>
      <p v-if="!store.library?.personal.length" class="sticker-empty">没有可选的自用贴纸。</p>
      <div class="sticker-tile-grid">
        <button v-for="item in store.library?.personal" :key="item.id" class="sticker-tile" type="button" @click="copy(item.id,item.label)">
          <StickerImage :path="stickerApi.tileImage(item.id)" :alt="item.label" /><small>{{ item.label }}</small>
        </button>
      </div>
    </el-dialog>
    <el-drawer v-model="preview" title="商城预览" size="min(510px,100%)" append-to-body>
      <template v-if="draft">
        <div class="preview-art sticker-art" :class="{ 'sticker-preview-dark': dark }">
          <StickerImage v-if="draft.items[draft.coverPosition]" :path="assetPath(draft.items[draft.coverPosition].assetId)" alt="套装封面" />
          <div><h2>{{ draft.title || '未命名套装' }}</h2><p>{{ draft.author }}</p></div>
          <el-button size="small" @click="dark=!dark">{{ dark ? '浅色背景' : '深色背景' }}</el-button>
        </div>
        <p>{{ draft.description }}</p>
        <div class="sticker-tile-grid"><div v-for="(item,index) in draft.items" :key="index" class="sticker-tile">
          <StickerImage :path="assetPath(item.assetId)" :alt="item.label" /><small>{{ item.label }}</small>
        </div></div>
      </template>
    </el-drawer>
  </main>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { stickerApi, stickerCategories, stickerError, stickerStatus, type StickerDraft, type StickerWork } from '@/api/sticker'
import { useStickerStore } from '@/stores/sticker'
import { useUserStore } from '@/stores/user'
import StickerImage from '@/components/sticker/StickerImage.vue'
import StickerPersonalEditor from '@/components/sticker/StickerPersonalEditor.vue'

const route=useRoute(), router=useRouter(), store=useStickerStore(), userStore=useUserStore()
const works=ref<StickerWork[]>([]), work=ref<StickerWork>(), draft=ref<StickerDraft>(), savedAssets=ref(new Set<number>())
const busy=ref(false), loading=ref(false), loadFailed=ref(false), dirty=ref(false), saving=ref(false), more=ref(false)
const error=ref(''), assetError=ref(''), uploadProgress=ref(''), uploading=ref(false), dragging=ref(false)
const imageInput=ref<HTMLInputElement>(), proofInput=ref<HTMLInputElement>(), preview=ref(false), dark=ref(false)
const personalEditor=ref(false), personalPicker=ref(false)
const editable=computed(() => draft.value && work.value?.version.state==='DRAFT' && store.availability?.submissions!==false)
const canRevise=computed(() => store.availability?.submissions && work.value && (work.value.version.state==='CHANGES' ||
  work.value.version.state==='APPROVED' && work.value.pack.currentVersionId===work.value.version.id))
const status=computed(() => work.value ? formatStatus(work.value) : '')
let generation=0, mutation=0, sortStart=-1, apply=false
let scheduled: ReturnType<typeof setTimeout> | undefined
let inFlight: Promise<boolean> | undefined

function formatStatus(entry: StickerWork) {
  const {pack,version}=entry
  if (version.state==='APPROVED') return pack.currentVersionId===version.id ? stickerStatus[pack.visibility] : '待发布'
  return stickerStatus[version.state] || version.state
}
function show(value: StickerWork) {
  apply=true; work.value=value
  const v=value.version
  const author=userStore.currentUser?.nickname || userStore.currentUser?.username || ''
  draft.value={ revision:value.pack.revision,title:v.title,description:v.description,author:v.author || (v.state==='DRAFT'?author.slice(0,24):''),
    category:v.category, rightsKind:v.rightsKind, license:v.license, rights:v.rights, proofAssetId:v.proofAssetId,
    coverPosition:v.coverPosition,items:value.items.map(i=>({assetId:i.assetId,label:i.label})) }
  savedAssets.value=new Set(value.items.map(item=>item.assetId))
  dirty.value=false; apply=false
}
async function loadList(append=false) {
  const rows=await stickerApi.works(append ? works.value.slice(-1)[0]?.pack.id : undefined)
  works.value=append?[...works.value,...rows]:rows; more.value=rows.length===30
}
async function loadMore() {
  try { await loadList(true) } catch(e) { error.value=stickerError(e) }
}
async function load() {
  const id=Number(route.params.id), sequence=++generation
  clearTimeout(scheduled); error.value=''; assetError.value=''; loadFailed.value=false; loading.value=true
  work.value=undefined; draft.value=undefined; dirty.value=false
  try {
    if (id) {
      const value=await stickerApi.work(id)
      if (generation===sequence) show(value)
    } else await loadList()
  } catch(e) {
    if (generation===sequence) { error.value=stickerError(e); loadFailed.value=true }
  } finally { if (generation===sequence) loading.value=false }
}
watch(() => route.params.id, () => void load(), {immediate:true})
watch(draft, () => {
  if (apply || !editable.value) return
  mutation++; dirty.value=true
  clearTimeout(scheduled)
  scheduled=setTimeout(() => { void persist() },600)
}, {deep:true,flush:'sync'})
onUnmounted(() => { generation++; clearTimeout(scheduled) })
onBeforeRouteLeave(async () => !uploading.value && await flush())
onBeforeRouteUpdate(async () => !uploading.value && await flush())

function persist() {
  if (inFlight) return inFlight
  if (!dirty.value || !draft.value || !work.value) return Promise.resolve(true)
  const stamp=mutation, sequence=generation, body=JSON.parse(JSON.stringify(draft.value)) as StickerDraft
  const id=work.value.pack.id
  saving.value=true; error.value=''
  inFlight=stickerApi.save(id,body).then(value => {
    if (sequence===generation && draft.value) {
      apply=true
      draft.value.revision=value.pack.revision; work.value=value
      savedAssets.value=new Set(value.items.map(item=>item.assetId))
      apply=false
      dirty.value=mutation!==stamp
    }
    return true
  }).catch(e => { if (sequence===generation) error.value=stickerError(e); return false })
    .then(success => {
      if (success && dirty.value && sequence===generation) {
        clearTimeout(scheduled)
        scheduled=setTimeout(() => { void persist() },600)
      }
      return success
    }).finally(() => { saving.value=false; inFlight=undefined })
  return inFlight
}
async function flush() {
  clearTimeout(scheduled)
  if (inFlight && !await inFlight) return false
  while (dirty.value) if (!await persist()) return false
  return true
}
async function transition(kind: 'submit' | 'withdraw' | 'revise') {
  if (!work.value || busy.value) return
  busy.value=true; error.value=''
  try {
    if (!await flush()) return
    const result=await stickerApi[kind](work.value.pack.id,work.value.pack.revision)
    show(result)
    if (kind==='submit') ElMessage.success('已提交审核')
    if (kind==='withdraw') ElMessage.success('已撤回至草稿')
  } catch(e) { error.value=stickerError(e) } finally { busy.value=false }
}
async function create() {
  busy.value=true
  try { const value=await stickerApi.create(); await router.push({ name: 'StickerStudio', params: { id: value.pack.id } }) }
  catch(e) { error.value=stickerError(e) } finally { busy.value=false }
}
function assetPath(id:number) {
  return savedAssets.value.has(id) && work.value ? stickerApi.workImage(work.value.pack.id,id) : stickerApi.image(id,true)
}
function chooseFiles(e:Event) {
  const input=e.currentTarget as HTMLInputElement
  const files=Array.from(input.files || [])
  input.value=''
  void upload(files)
}
function dropFiles(e:DragEvent) { dragging.value=false; void upload(Array.from(e.dataTransfer?.files || [])) }
function canUpload(file:File) {
  return ['image/png','image/jpeg','image/webp'].includes(file.type) && file.size<=2*1024*1024
}
async function upload(files:File[]) {
  if (!draft.value || !editable.value || uploading.value || !files.length) return
  uploading.value=true; assetError.value=''
  const left=24-draft.value.items.length
  const errors=files.length>left?['超过 24 张的图片未加入']:[]
  try {
    for (let i=0;i<Math.min(files.length,left);i++) {
      const file=files[i]
      uploadProgress.value=(i+1)+' / '+Math.min(files.length,left)
      try {
        if(!canUpload(file)) throw {msg:'请选择 2 MiB 以内的静态图片'}
        const asset=await stickerApi.upload(file,file.name)
        draft.value.items.push({assetId:asset.id,label:Array.from(file.name.replace(/\.[^.]+$/,'')).slice(0,16).join('')})
      } catch(e) { errors.push(file.name+' · '+stickerError(e)) }
    }
  } finally { uploading.value=false; assetError.value=errors.join('。') }
}
async function chooseProof(e:Event) {
  const input=e.currentTarget as HTMLInputElement, file=input.files?.[0]
  input.value=''
  if (!draft.value || !file || uploading.value) return
  uploading.value=true
  try {
    if (!canUpload(file)) throw {msg:'请选择 2 MiB 以内的授权图片'}
    draft.value.proofAssetId=(await stickerApi.upload(file,file.name)).id
  } catch(e) { error.value=stickerError(e) } finally { uploading.value=false }
}
function dragOrder(e:DragEvent,index:number) {
  if (!editable.value) return
  sortStart=index; e.dataTransfer?.setData('application/x-wujie-sticker',String(index))
}
function dropOrder(index:number) { if (sortStart>=0) { move(sortStart,index); sortStart=-1 } }
function move(from:number,to:number) {
  if (!draft.value || !editable.value || from===to || to<0) return
  const {items,coverPosition}=draft.value, cover=items[coverPosition]
  items.splice(to,0,items.splice(from,1)[0])
  draft.value.coverPosition=Math.max(0,items.indexOf(cover))
}
function remove(index:number) {
  if (!draft.value) return
  const {items,coverPosition}=draft.value, cover=items[coverPosition]
  items.splice(index,1); draft.value.coverPosition=Math.max(0,items.indexOf(cover))
}
async function openPersonal() {
  try { await store.refresh(); personalPicker.value=true } catch(e) { error.value=stickerError(e) }
}
async function copy(id:number,label:string) {
  if (!draft.value || draft.value.items.length>=24) return
  try {
    const result=await stickerApi.personalSource(id)
    if (!draft.value || draft.value.items.length>=24) return
    draft.value.items.push({assetId:result.id,label}); personalPicker.value=false
  } catch(e) { assetError.value=stickerError(e) }
}
</script>

<style scoped>
.studio-select { width:100%; min-height:32px; border:1px solid var(--el-border-color);
  border-radius:var(--el-border-radius-base); background:var(--el-fill-color-blank); color:var(--el-text-color-regular); padding:0 9px; }
.studio-select:disabled { background:var(--el-disabled-bg-color); color:var(--el-disabled-text-color); }
.studio-start { display:flex; flex-wrap:wrap; align-items:center; justify-content:space-between; gap:12px; background:var(--el-color-primary-light-9); }
.studio-start h2 { margin:0; font-size:19px; }
.studio-start p { margin:6px 0 0; }
.work-grid { display:grid; grid-template-columns:repeat(auto-fill,minmax(min(100%,240px),1fr)); gap:10px; }
.work-row h3 { margin:8px 0; overflow-wrap:anywhere; }
.work-review { background:var(--el-color-warning-light-9); color:var(--el-color-warning-dark-2); border-radius:9px; padding:10px; margin-bottom:12px; }
.work-review p { margin:5px 0 0; }
.editor-grid { display:grid; grid-template-columns:minmax(0,1.5fr) minmax(270px,1fr); gap:12px; align-items:start; }
.editor-heading { margin:0 0 12px; }
.editor-heading h2 { margin-bottom:4px; }
.asset-drop { border:1px dashed var(--el-color-primary-light-5); background:var(--el-color-primary-light-9); border-radius:10px; display:grid; place-items:center; gap:9px; padding:15px; }
.asset-drop.dragging { border-color:var(--el-color-primary); background:var(--el-color-primary-light-8); }
.editor-assets { grid-template-columns:repeat(auto-fill,minmax(106px,1fr)); margin-top:12px; }
.editor-tile { padding:5px; border:1px solid var(--el-border-color-light); border-radius:9px; }
.asset-preview { display:block; position:relative; height:85px; border-radius:7px; margin-bottom:5px; }
.asset-preview[draggable="true"] { cursor:grab; }
.asset-preview .el-tag { position:absolute; top:3px; left:3px; }
.tile-actions { gap:4px; flex-wrap:nowrap; justify-content:space-between; }
.tile-actions button { font-size:11px; padding-inline:1px; }
.proof-thumbnail { width:50px; height:50px; margin-left:7px; }
.preview-art { display:flex; align-items:center; gap:9px; padding:8px; border-radius:12px; }
.preview-art h2 { font-size:20px; }
.preview-art .sticker-image { width:85px; height:85px; }
.preview-art .el-button { margin-left:auto; }
@media(max-width:790px) { .editor-grid { grid-template-columns:1fr; } }
</style>

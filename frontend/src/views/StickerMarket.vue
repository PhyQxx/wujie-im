<template>
  <main class="sticker-page" aria-labelledby="market-title">
    <div class="sticker-content">
      <header class="sticker-heading">
        <div><h1 id="market-title">表情商城</h1><p>预览套装，添加后就能在聊天里使用。</p></div>
        <div class="sticker-actions">
          <el-button @click="showLibrary = true">我的表情</el-button>
          <el-button v-if="store.availability?.submissions" type="primary" @click="router.push({ name: 'StickerStudio' })">创作表情</el-button>
          <el-button v-if="conversation" @click="returnToChat()">返回聊天</el-button>
        </div>
      </header>
      <div class="market-filters">
        <nav class="sticker-actions" aria-label="商城分类">
          <el-button v-for="option in filters" :key="option[0]" :type="category === option[0] ? 'primary' : 'default'"
            :plain="category === option[0]" :aria-pressed="category === option[0]" @click="category = option[0]">{{ option[1] }}</el-button>
        </nav>
        <el-input v-model="query" clearable prefix-icon="Search" placeholder="搜索套装、作者或贴纸" aria-label="搜索套装、作者或贴纸" maxlength="80" />
      </div>
      <p v-if="error" class="sticker-error" role="alert">{{ error }} <el-button link @click="load()">重试</el-button></p>
      <p v-else-if="loading && !packs.length" class="sticker-empty" role="status">正在加载套装…</p>
      <div v-else-if="!packs.length" class="sticker-empty">没有找到表情套装。</div>
      <section v-if="feature" class="market-hero sticker-art" :class="feature.category.toLowerCase()">
        <div>
          <span class="market-tag">精选套装</span>
          <h2>{{ feature.title }}</h2>
          <p>{{ feature.description }}</p>
          <small>{{ feature.author }} · {{ feature.count }} 张</small>
          <div class="sticker-actions">
            <el-button type="primary" @click="openPack(feature.id)">查看套装</el-button>
            <el-button :loading="busyId === feature.id" @click="addOrOpen(feature)">{{ feature.installed ? '已添加' : '添加表情' }}</el-button>
          </div>
        </div>
        <div class="hero-preview" aria-hidden="true">
          <span v-for="item in heroItems" :key="item.id" class="hero-sticker"><StickerImage :path="stickerApi.tileImage(item.id,false)" alt="" /></span>
        </div>
      </section>
      <div v-if="packs.length" class="sticker-section">
        <h2>{{ query.trim() ? '搜索结果' : feature ? '发现更多' : '表情套装' }}</h2>
        <el-radio-group v-model="sort" size="small" aria-label="商城排序">
          <el-radio-button label="FEATURED">精选</el-radio-button><el-radio-button label="LATEST">最新</el-radio-button>
        </el-radio-group>
      </div>
      <div class="market-grid">
        <article v-for="pack in packs.filter(item => item.id !== feature?.id)" :key="pack.id" class="sticker-paper market-card">
          <button class="market-cover sticker-art" :class="pack.category.toLowerCase()" type="button" :aria-label="'查看'+pack.title" @click="openPack(pack.id)">
            <span class="market-tag">{{ categoryName(pack.category) }}</span>
            <StickerImage v-if="pack.cover" :path="stickerApi.tileImage(pack.cover.id,false)" :alt="pack.cover.label" />
          </button>
          <div class="market-info">
            <div class="sticker-section"><button class="pack-name" type="button" @click="openPack(pack.id)">{{ pack.title }}</button>
              <el-button size="small" :type="pack.installed ? 'default' : 'primary'" plain :loading="busyId === pack.id"
                @click="addOrOpen(pack)">{{ pack.installed ? '已添加' : '添加' }}</el-button></div>
            <small>{{ pack.author }} · {{ pack.count }} 张</small>
            <p>{{ pack.description }}</p>
          </div>
        </article>
      </div>
      <el-button v-if="cursor" class="load-stickers" :loading="loading" @click="load(true)">加载更多</el-button>
    </div>
    <StickerLibraryDrawer v-model="showLibrary" @pack="openPack" @update:model-value="libraryClosed" />
    <el-drawer v-model="showPack" title="套装详情" size="min(510px,100%)" append-to-body @closed="closePack">
      <p v-if="detailError" class="sticker-error" role="alert">{{ detailError }}</p>
      <p v-else-if="!detail" class="sticker-empty" role="status">正在加载套装…</p>
      <template v-else>
        <div class="detail-art sticker-art" :class="{ 'sticker-preview-dark': dark }">
          <StickerImage v-if="preview" :path="stickerApi.tileImage(preview.id,false)" :alt="preview.label" live />
          <div><strong>{{ detail.title }}</strong><p>{{ preview?.label }}</p></div>
          <el-button size="small" @click="dark=!dark">{{ dark ? '浅色背景' : '深色背景' }}</el-button>
        </div>
        <p class="detail-meta">{{ detail.author }} · v{{ detail.version }} · {{ stickerSource[detail.source] }} · {{ detail.count }} 张</p>
        <p>{{ detail.description }}</p>
        <p v-if="detail.visibility === 'UNLISTED'" class="sticker-muted">套装已下架，你仍可在聊天中使用。</p>
        <p v-if="detail.license" class="sticker-muted">{{ detail.license }}
          <el-button v-if="detail.source==='OPEN_SOURCE'" link @click="showLicense">查看开源许可</el-button>
        </p>
        <div class="sticker-section"><h3>全部表情</h3></div>
        <div class="sticker-tile-grid">
          <button v-for="item in detail.items" :key="item.id" type="button" class="sticker-tile" :class="{ 'is-selected': item.id === preview?.id }"
            :aria-pressed="item.id===preview?.id" @click="selected = item.id">
            <StickerImage :path="stickerApi.tileImage(item.id)" :alt="item.label" /><small>{{ item.label }}</small>
          </button>
        </div>
      </template>
      <template v-if="detail" #footer>
        <div class="sticker-actions detail-footer">
          <el-button @click="report = true">举报</el-button>
          <el-button v-if="detail.installed" type="primary" @click="returnToChat(detail.id)">去聊天使用</el-button>
          <el-button v-else type="primary" :loading="busyId === detail.id" @click="install(detail.id)">添加表情</el-button>
        </div>
      </template>
    </el-drawer>
    <StickerReportDialog v-if="detail" v-model="report" :pack="detail.id" />
    <el-dialog v-model="licenseOpen" title="Fluent Emoji · MIT 许可" width="min(670px, 94vw)" append-to-body><pre class="license">{{ licenseText }}</pre></el-dialog>
  </main>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { stickerApi, stickerCategories, stickerError, stickerSource, type StickerPack } from '@/api/sticker'
import { useStickerStore } from '@/stores/sticker'
import StickerImage from '@/components/sticker/StickerImage.vue'
import StickerLibraryDrawer from '@/components/sticker/StickerLibraryDrawer.vue'
import StickerReportDialog from '@/components/sticker/StickerReportDialog.vue'

const route = useRoute(), router = useRouter(), store = useStickerStore()
const filters = [['','全部'],...stickerCategories] as const
const category = ref(''), sort = ref('FEATURED'), query = ref('')
const packs = ref<StickerPack[]>([]), cursor = ref<string>(), detail = ref<StickerPack>(), heroDetail = ref<StickerPack>()
const loading = ref(false), error = ref(''), detailError = ref(''), busyId = ref<number>(), selected = ref<number>()
const showPack = ref(false), showLibrary = ref(false), dark = ref(false), report = ref(false)
const licenseOpen=ref(false), licenseText=ref('')
const conversation = computed(() => Number(route.query.from) || undefined)
const feature = computed(() => !category.value && !query.value.trim() && sort.value === 'FEATURED' ? packs.value.find(p => p.featuredRank > 0) : undefined)
const heroItems = computed(() => heroDetail.value?.items.slice(0,3) || (feature.value?.cover ? [feature.value.cover] : []))
const preview = computed(() => detail.value?.items.find(i => i.id === selected.value) || detail.value?.cover)
const categoryName = (value: string) => stickerCategories.find(cat => cat[0] === value)?.[1] || value
let queryVersion=0, detailVersion=0
let timeout: ReturnType<typeof setTimeout>

async function load(append = false) {
  const sequence = ++queryVersion
  error.value = ''; loading.value = true
  try {
    const response = await stickerApi.market({ category:category.value || undefined, sort:sort.value,
      q:query.value.trim(), cursor:append ? cursor.value : undefined })
    if (sequence !== queryVersion) return
    packs.value = append ? [...packs.value,...response.packs.filter(p => !packs.value.some(item => item.id===p.id))] : response.packs
    cursor.value = response.nextCursor || undefined
  } catch(e) {
    if (sequence === queryVersion) { if (!append) packs.value = []; error.value = stickerError(e) }
  } finally { if (sequence === queryVersion) loading.value=false }
}
watch([category,sort,query], () => {
  queryVersion++
  clearTimeout(timeout)
  timeout = setTimeout(() => { void load() },150)
})
watch(() => feature.value?.id, async id => {
  heroDetail.value=undefined
  if (id) {
    const value = await stickerApi.pack(id).catch(() => undefined)
    if (feature.value?.id===id) heroDetail.value=value
  }
})
watch(() => route.query.pack, id => {
  if (Number(id)>0) void openPack(Number(id))
}, { immediate:true })
onUnmounted(() => { queryVersion++; detailVersion++; clearTimeout(timeout) })
void load()

async function openPack(id: number) {
  const sequence = ++detailVersion
  showLibrary.value=false; showPack.value=true; detail.value=undefined; detailError.value=''; selected.value=undefined; dark.value=false
  try {
    const value = await stickerApi.pack(id)
    if (sequence===detailVersion) detail.value=value
  } catch(e) { if (sequence===detailVersion) detailError.value=stickerError(e) }
}
function closePack() {
  if (showPack.value) return
  detailVersion++
  if (route.query.pack) void router.replace({ query:{ ...route.query,pack:undefined } })
}
async function install(id: number) {
  if (busyId.value) return
  busyId.value=id
  try {
    await stickerApi.install(id)
    if (detail.value?.id===id) detail.value={...detail.value,installed:true}
    packs.value=packs.value.map(p => p.id===id ? {...p,installed:true} : p)
    void store.changed().catch(() => {})
    ElMessage.success('已添加到我的表情')
  } catch(e) { ElMessage.error(stickerError(e)); void load() } finally { busyId.value=undefined }
}
function addOrOpen(pack: StickerPack) {
  if (pack.installed) void openPack(pack.id); else void install(pack.id)
}
function libraryClosed(open: boolean) { if (!open) void load() }
function returnToChat(pack?: number) {
  store.activePack=pack
  void router.push({ path:'/conversation', query: conversation.value ? { conversation:String(conversation.value) } : {} })
}
async function showLicense() {
  try {
    licenseText.value=await (await stickerApi.blob('/stickers/open-source-license')).text()
    licenseOpen.value=true
  } catch(e) { ElMessage.error(stickerError(e)) }
}
</script>

<style scoped>
.market-filters { display:flex; flex-wrap:wrap; gap:10px; justify-content:space-between; margin-bottom:16px; }
.market-filters>.el-input { width:min(260px,100%); }
.market-hero { min-height:256px; border-radius:22px; overflow:hidden; display:grid; grid-template-columns:1fr 1fr; align-items:center; padding:26px 34px; gap:12px; }
.market-hero h2 { font-size:clamp(30px,4vw,52px); margin:9px 0; line-height:1.2; letter-spacing:-.05em; }
.market-hero p { margin:0 0 10px; }
.market-hero small { display:block; margin-bottom:15px; }
.hero-preview { display:flex; align-items:center; justify-content:center; }
.hero-sticker { width:32%; max-width:166px; aspect-ratio:1; border-radius:24%; display:block; background:#fff9; padding:6px; box-shadow:0 8px 23px #42246733; transform:rotate(-12deg) translateX(7%); }
.hero-sticker:nth-child(2) { width:39%; transform:rotate(-4deg); z-index:1; background:#fff7f4; }
.hero-sticker:nth-child(3) { transform:rotate(12deg) translateX(-7%); background:#e3f7ff; }
.market-grid { display:grid; grid-template-columns:repeat(auto-fill,minmax(min(100%,240px),1fr)); gap:11px; }
.market-card { overflow:hidden; padding:0; }
.market-cover { width:100%; height:128px; position:relative; display:grid; place-items:center; border:0; cursor:pointer; }
.market-cover .sticker-image { width:112px; height:112px; }
.market-tag { display:inline-block; border-radius:6px; background:#fff; color:#4a3c99; font-size:12px; line-height:1.3; padding:5px 8px; font-weight:650; }
.market-cover .market-tag { position:absolute; top:9px; left:9px; }
.market-info { padding:0 11px 11px; }
.market-info .sticker-section { margin:10px 0 4px; }
.pack-name { background:none; border:0; text-align:left; color:inherit; font:inherit; font-size:16px; font-weight:750; padding:0; cursor:pointer; overflow-wrap:anywhere; }
.market-info p,.market-info small,.detail-meta { color:var(--text-secondary,#6b7280); }
.market-info p { margin:6px 0 0; line-height:1.5; }
.load-stickers { margin:15px auto 0; display:block; }
.detail-art { border-radius:14px; padding:10px; display:flex; align-items:center; gap:11px; }
.detail-art .sticker-image { width:100px; height:100px; flex:0 0 100px; }
.detail-art strong { font-size:20px; }
.detail-art p { margin:7px 0 0; }
.detail-art button { margin-left:auto; align-self:flex-start; }
.detail-footer { justify-content:flex-end; }
.license { white-space:pre-wrap; overflow-wrap:anywhere; }
@media(max-width:650px) {
  .market-hero { grid-template-columns:1fr; padding:15px; }
  .hero-preview { max-width:260px; justify-self:center; }
  .detail-art .sticker-image { width:65px;height:65px;flex-basis:65px; }
}
</style>

<template>
  <main class="sticker-page" aria-labelledby="sticker-admin-title">
    <div class="sticker-content">
      <header class="sticker-heading">
        <div><h1 id="sticker-admin-title">表情管理</h1><p>审核投稿、维护商城套装和处理举报。</p></div>
        <div v-if="can('publish')" class="sticker-actions">
          <el-button @click="showImports">导入开源套装</el-button>
          <el-button type="primary" @click="createOfficial">新建官方套装</el-button>
        </div>
      </header>
      <p v-if="error" class="sticker-error" role="alert">{{ error }} <el-button link @click="load()">重试</el-button></p>
      <p v-if="!initialized" role="status" class="sticker-empty">正在检查表情管理权限…</p>
      <p v-else-if="!tabs.length" class="sticker-empty">当前账号没有表情管理权限。</p>
      <section v-else class="sticker-paper queue">
        <div class="queue-tools">
          <nav class="sticker-actions" aria-label="管理状态">
            <el-button v-for="tab in tabs" :key="tab[0]" :type="state===tab[0]?'primary':'default'" :plain="state===tab[0]"
              :aria-pressed="state===tab[0]" @click="state=tab[0]">{{ tab[1] }}</el-button>
          </nav>
          <el-input v-if="packTab" v-model="query" clearable aria-label="搜索管理套装" maxlength="80" placeholder="套装、作者或来源" @keyup.enter="load()" />
          <el-checkbox v-if="state==='REPORTS'" v-model="closedReports">已处理</el-checkbox>
        </div>
        <p v-if="loading" role="status" class="sticker-empty">正在加载…</p>
        <template v-else-if="packTab">
          <el-table :data="rows" empty-text="当前没有相关套装" row-key="pack.id">
            <el-table-column label="套装" min-width="180">
              <template #default="{ row }"><strong>{{ row.version.title || '未命名作品' }}</strong><div class="sticker-muted">{{ row.version.author }} · v{{ row.version.number }}</div></template>
            </el-table-column>
            <el-table-column label="来源" width="110"><template #default="{ row }">{{ stickerSource[row.pack.source] }}</template></el-table-column>
            <el-table-column label="状态" width="130"><template #default="{ row }"><el-tag>{{ tabName(state) }}</el-tag></template></el-table-column>
            <el-table-column label="操作" width="116"><template #default="{ row }">
              <el-button v-if="state==='DRAFT' && row.pack.ownerId===userId" link type="primary" @click="router.push({ name: 'StickerStudio', params: { id: row.pack.id } })">继续编辑</el-button>
              <el-button v-else link type="primary" @click="open(row)">{{ state==='PENDING' ? '去审核' : state==='APPROVED' ? '查看并发布' : '查看套装' }}</el-button>
            </template></el-table-column>
          </el-table>
        </template>
        <template v-else-if="state==='REPORTS'">
          <p v-if="!reports.length" class="sticker-empty">没有相关举报。</p>
          <article v-for="entry in reports" :key="entry.id" class="record">
            <div><strong>{{ reportReasons[entry.reason] }} · 举报 #{{ entry.id }}</strong>
              <p>{{ entry.targetKind==='PACK'?'套装':'消息' }} #{{ entry.targetId }} · {{ entry.detail || '无补充说明' }}</p>
              <small v-if="entry.resolution">处理结论 · {{ entry.resolution }}</small></div>
            <el-button link type="primary" @click="showReport(entry)">查看举报</el-button>
          </article>
        </template>
        <template v-else-if="state==='AUDIT'">
          <p v-if="!audit.length" class="sticker-empty">没有操作记录。</p>
          <article v-for="entry in audit" :key="entry.id" class="record">
            <div><strong>{{ actionNames[entry.action] || entry.action }}{{ entry.packId ? ' · 套装 #'+entry.packId : '' }}</strong>
              <p>{{ entry.actorId ? '账号 #'+entry.actorId : '系统' }} · {{ time(entry.createdAt) }}</p><p v-if="entry.note">{{ entry.note }}</p></div>
            <el-tag v-if="entry.nextState">{{ stickerStatus[entry.nextState] || entry.nextState }}</el-tag>
          </article>
        </template>
        <div v-else-if="state==='GRANTS'" class="grants">
          <el-form @submit.prevent="loadGrants">
            <el-form-item label="账号 ID"><el-input-number v-model="grantUser" :min="1" :precision="0" aria-label="账号 ID" /><el-button native-type="submit">查询权限</el-button></el-form-item>
          </el-form>
          <template v-if="loadedGrant===grantUser && grantUser">
            <div v-for="permission in permissionNames" :key="permission[0]" class="record"><span>{{ permission[1] }}</span>
              <el-switch :model-value="grants.includes('sticker:'+permission[0])" :disabled="busy" :aria-label="permission[1]"
                @change="toggleGrant(permission[0],Boolean($event))" /></div>
          </template>
        </div>
        <el-button v-if="more" class="more" :loading="loading" @click="load(true)">加载更多</el-button>
      </section>
    </div>
    <el-drawer v-model="drawer" title="套装审核与维护" size="min(570px,100%)" append-to-body>
      <p v-if="drawerError" class="sticker-error" role="alert">{{ drawerError }}</p>
      <p v-if="detailLoading" class="sticker-empty" role="status">正在加载套装…</p>
      <template v-else-if="detail">
        <div class="sticker-section drawer-title"><div><h2>{{ detail.version.title || '未命名作品' }}</h2>
          <small>{{ detail.version.author }} · {{ stickerSource[detail.pack.source] }}</small></div>
          <el-select v-if="versions.length>1" :model-value="detail.version.id" aria-label="查看历史版本" @change="selectVersion">
            <el-option v-for="version in versions" :key="version.id" :value="version.id" :label="'v'+version.number+' · '+stickerStatus[version.state]" />
          </el-select><el-tag v-else>v{{ detail.version.number }}</el-tag>
        </div>
        <p>{{ detail.version.description }}</p>
        <p class="sticker-muted">{{ stickerStatus[detail.version.state] }} · {{ stickerStatus[detail.pack.visibility] }}</p>
        <div class="sticker-section"><h3>贴纸预览</h3><el-button size="small" @click="dark=!dark">{{ dark?'浅色背景':'深色背景' }}</el-button></div>
        <div class="sticker-tile-grid review-grid" :class="{ 'sticker-preview-dark':dark }">
          <button v-for="item in detail.items" :key="item.id" class="sticker-tile" type="button"
            :class="{ 'is-selected':selected?.id===item.id }" @click="selected=item">
            <StickerImage :path="previewPath(item.assetId)" :alt="item.label" /><small>{{ item.label }}{{ item.blocked ? ' · 已停用' : '' }}</small>
          </button>
        </div>
        <div v-if="selected" class="sticker-paper selected-art" :class="{ 'sticker-preview-dark':dark }">
          <StickerImage :path="previewPath(selected.assetId,false)" :alt="selected.label" />
          <strong>{{ selected.label }}</strong>
          <el-button v-if="can('moderate')" :type="selected.blocked?'default':'danger'" plain size="small" :loading="busy" @click="assetAction(selected.assetId,!selected.blocked)">
            {{ selected.blocked ? '复核并解除停用' : '违规停用此贴纸' }}</el-button>
        </div>
        <div class="sticker-paper evidence"><strong>作者申报与授权</strong>
          <p>{{ detail.version.rights ? '已确认传播权利' : '缺少权利声明' }}</p>
          <p v-if="detail.version.license">{{ detail.version.license }}</p>
          <StickerImage v-if="detail.version.proofAssetId" :path="previewPath(detail.version.proofAssetId,false)" alt="授权凭证" />
        </div>
        <p v-if="detail.version.note" class="sticker-muted">此前处理意见 · {{ detail.version.note }}</p>
        <el-form label-position="top" @submit.prevent>
          <el-form-item label="处理说明"><el-input v-model="note" type="textarea" aria-label="处理说明" maxlength="200"
            placeholder="退回、下架、停用和解除停用时必填" /></el-form-item>
          <el-form-item v-if="actions.includes('FEATURE')" label="商城推荐权重">
            <el-input-number v-model="rank" :min="0" :max="999" :precision="0" aria-label="商城推荐权重" /><small class="sticker-muted">0 为取消推荐</small>
          </el-form-item>
        </el-form>
      </template>
      <template v-if="detail && !detailLoading" #footer>
        <div class="sticker-actions admin-footer">
          <el-button v-if="can('publish') && store.availability?.submissions && detail.pack.source!=='COMMUNITY' && detail.version.id===detail.pack.currentVersionId"
            :loading="busy" @click="reviseOfficial">编辑官方套装</el-button>
          <el-button v-for="action in actions" :key="action" :type="action==='BLOCK'?'danger':['PUBLISH','APPROVE'].includes(action)?'primary':'default'"
            :loading="busy && pendingAction===action" :disabled="busy" @click="run(action)">{{ actionNames[action] }}</el-button>
        </div>
      </template>
    </el-drawer>
    <el-dialog v-model="importOpen" title="导入内置开源套装" width="min(470px,94vw)" append-to-body>
      <p>素材来自固定版本的 Microsoft Fluent Emoji。导入后可编辑草稿并提审。</p>
      <div v-for="entry in imports" :key="entry.key" class="record">
        <span>{{ entry.title }} · {{ entry.count }} 张</span><el-button size="small" :loading="busy" @click="importSource(entry.key)">导入草稿</el-button>
      </div>
    </el-dialog>
    <el-drawer v-model="reportOpen" title="处理举报" size="min(500px,100%)" append-to-body>
      <template v-if="report">
        <p><strong>{{ reportReasons[report.reason] }}</strong></p>
        <p>{{ report.detail || '无补充说明' }}</p>
        <p class="sticker-muted">举报人账号 #{{ report.reporterId }} · {{ time(report.createdAt) }}</p>
        <StickerImage v-if="report.assetId" class="report-art sticker-art" :path="stickerApi.evidence(report.id)" alt="举报涉及贴纸" />
        <p v-if="report.resolution">{{ report.resolution }}</p>
        <el-input v-model="note" type="textarea" aria-label="举报处理结论" placeholder="填写处理结论或停用原因" maxlength="200" />
        <p v-if="drawerError" class="sticker-error" role="alert">{{ drawerError }}</p>
        <div class="sticker-actions more">
          <el-button v-if="report.packId" :disabled="busy" @click="openReportedPack(report.packId)">查看涉及套装</el-button>
          <el-button v-if="report.assetId" type="danger" plain :loading="busy" @click="assetAction(report.assetId,true)">停用举报素材</el-button>
          <el-button v-if="report.status==='OPEN'" type="primary" :loading="busy" @click="resolveReport">完成处理</el-button>
        </div>
      </template>
    </el-drawer>
  </main>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { stickerApi, stickerError, stickerStatus, stickerSource, type StickerWork, type StickerVersion,
  type StickerItem, type StickerReport, type StickerEvent } from '@/api/sticker'
import { useStickerStore } from '@/stores/sticker'
import { desktopId } from '@/utils/desktop'
import StickerImage from '@/components/sticker/StickerImage.vue'

const router=useRouter(), store=useStickerStore(), userId=Number(localStorage.getItem('userId'))
const state=ref(''), query=ref(''), closedReports=ref(false), rows=ref<StickerWork[]>([]), reports=ref<StickerReport[]>([]), audit=ref<StickerEvent[]>([])
const error=ref(''), drawerError=ref(''), loading=ref(false), initialized=ref(false), busy=ref(false), more=ref(false)
const drawer=ref(false), detailLoading=ref(false), detail=ref<StickerWork>(), versions=ref<StickerVersion[]>([])
const selected=ref<StickerItem>(), note=ref(''), dark=ref(false), rank=ref(0), pendingAction=ref('')
const importOpen=ref(false), imports=ref<{key:string;title:string;count:number}[]>([])
const reportOpen=ref(false), report=ref<StickerReport>()
const grantUser=ref<number>(), loadedGrant=ref<number>(), grants=ref<string[]>([])
const can=(permission:string) => store.availability?.moderation.permissions.includes('sticker:'+permission)
const permissionNames=[['review','审核投稿'],['publish','运营发布'],['moderate','处理举报与停用'],['audit','查看审计']]
const allTabs=[['PENDING','待审核',()=>can('review')||can('audit')],['APPROVED','待发布',()=>can('publish')||can('review')||can('audit')],
  ['LIVE','已上架',()=>true],['UNLISTED','已下架',()=>true],['BLOCKED','违规停用',()=>true],
  ['DRAFT','官方草稿',()=>can('publish')],['REPORTS','举报',()=>can('moderate')],['AUDIT','审计记录',()=>can('audit')],
  ['GRANTS','权限分配',()=>store.availability?.moderation.canGrant]] as const
const tabs=computed(() => store.availability?.moderation.permissions.length ? allTabs.filter(tab=>tab[2]()) : [])
const packTab=computed(()=>!['REPORTS','AUDIT','GRANTS',''].includes(state.value))
const tabName=(id:string)=>allTabs.find(tab=>tab[0]===id)?.[1] || id
const actionNames:Record<string,string>={APPROVE:'通过审核',RETURN:'退回修改',PUBLISH:'发布到商城',UNLIST:'普通下架',
  FEATURE:'保存推荐权重',BLOCK:'违规停用',RESTORE:'复核通过，解除停用',CREATE:'创建作品',REVISE:'修订作品',
  SUBMIT:'提交审核',WITHDRAW:'撤回',SEED:'首发开源套装',RESOLVE_REPORT:'完成举报处理',BLOCK_ASSET:'停用单张贴纸',
  RESTORE_ASSET:'恢复单张贴纸',GRANT:'分配权限',REVOKE:'撤销权限'}
const reportReasons:Record<string,string>={COPYRIGHT:'版权问题',CONTENT:'内容违规',OTHER:'其他'}
const time=(value:string)=>value.replace('T',' ').slice(0,16)
const actions=computed(() => {
  const value=detail.value
  if (!value) return []
  const result:string[]=[]
  const {version,pack}=value
  if (version.state==='PENDING' && can('review') && pack.ownerId!==userId) return ['RETURN','APPROVE']
  if (version.state==='APPROVED' && pack.visibility!=='BLOCKED' &&
      (pack.currentVersionId!==version.id || pack.visibility==='UNLISTED') && can('publish') && store.availability?.moderation.publishing) result.push('PUBLISH')
  if (version.id!==pack.currentVersionId) return result
  if (pack.visibility==='LIVE' && can('publish')) result.push('FEATURE','UNLIST')
  if (['LIVE','UNLISTED'].includes(pack.visibility) && can('moderate')) result.push('BLOCK')
  if (pack.visibility==='BLOCKED' && can('moderate')) result.push('RESTORE')
  return result
})
let epoch=0, searchTimer:ReturnType<typeof setTimeout>, detailEpoch=0
let commandAttempt:{signature:string; key:string} | undefined
void store.check().then(() => { state.value=tabs.value[0]?.[0] || '' }).catch(e => { error.value=stickerError(e) })
  .finally(() => { initialized.value=true })
watch([state,query,closedReports],() => { clearTimeout(searchTimer); epoch++; searchTimer=setTimeout(()=>void load(),140) })
onUnmounted(()=>{epoch++;detailEpoch++;clearTimeout(searchTimer)})
async function load(append=false) {
  const id=++epoch
  if (!state.value || state.value==='GRANTS') { loading.value=false; more.value=false; return }
  loading.value=true; error.value=''
  try {
    if (state.value==='REPORTS') {
      const data=await stickerApi.reports(closedReports.value,append ? reports.value.slice(-1)[0]?.id : undefined)
      if (epoch===id) { reports.value=append?[...reports.value,...data]:data; more.value=data.length===30 }
    } else if (state.value==='AUDIT') {
      const data=await stickerApi.audit(append ? audit.value.slice(-1)[0]?.id : undefined)
      if (epoch===id) { audit.value=append?[...audit.value,...data]:data; more.value=data.length===50 }
    } else {
      const data=await stickerApi.queue(state.value,query.value,append ? rows.value.slice(-1)[0]?.pack.id : undefined)
      if (epoch===id) { rows.value=append?[...rows.value,...data]:data; more.value=data.length===30 }
    }
  } catch(e) { if (epoch===id) error.value=stickerError(e) }
  finally { if (epoch===id) loading.value=false }
}
async function open(entry:StickerWork) {
  note.value=''; dark.value=false; selected.value=undefined; detail.value=undefined; versions.value=[]; drawer.value=true
  const request=fetchDetail(entry.pack.id,entry.version.id)
  const sequence=detailEpoch
  const info=await request
  if (info && drawer.value && sequence===detailEpoch) {
    const values=await stickerApi.versions(entry.pack.id).catch(()=>[])
    if (sequence===detailEpoch) versions.value=values
  }
}
async function fetchDetail(pack:number,version:number) {
  const id=++detailEpoch
  detailLoading.value=true; drawerError.value=''
  try {
    const value=await stickerApi.moderationDetail(pack,version)
    if (id===detailEpoch) {
      detail.value=value; rank.value=value.pack.featuredRank
      selected.value=value.items.find(item=>item.id===selected.value?.id)
    }
    return value
  } catch(e) { if (id===detailEpoch) drawerError.value=stickerError(e) }
  finally { if (id===detailEpoch) detailLoading.value=false }
}
function selectVersion(id:number) { if(detail.value) { note.value=''; selected.value=undefined; void fetchDetail(detail.value.pack.id,id) } }
const previewPath=(asset:number,thumb=true)=>stickerApi.reviewImage(detail.value!.pack.id,detail.value!.version.id,asset,thumb)
async function run(action:string) {
  const value=detail.value
  if (!value) return
  busy.value=true; pendingAction.value=action; drawerError.value=''
  const input={revision:value.pack.revision,versionId:value.version.id,action,note:note.value.trim(),rank:rank.value}
  const signature=JSON.stringify([value.pack.id,input])
  const requestKey=commandAttempt?.signature===signature?commandAttempt.key:desktopId()
  commandAttempt={signature,key:requestKey}
  try {
    await stickerApi.command(value.pack.id,{...input,requestKey})
    commandAttempt=undefined; drawer.value=false
    store.change++; ElMessage.success(actionNames[action]+'成功')
    await load()
  } catch(e) {
    if ((e as {code?:number}).code===409) await fetchDetail(value.pack.id,value.version.id)
    drawerError.value=stickerError(e)
  } finally { pendingAction.value=''; busy.value=false }
}
async function reviseOfficial() {
  if (!detail.value) return
  busy.value=true
  try {
    const value=await stickerApi.reviseOfficial(detail.value.pack.id,detail.value.pack.revision)
    await router.push({ name: 'StickerStudio', params: { id: value.pack.id } })
  } catch(e) { drawerError.value=stickerError(e) } finally { busy.value=false }
}
async function openReportedPack(pack:number) {
  try {
    const value=await stickerApi.released(pack)
    reportOpen.value=false; await open(value)
  } catch(e) { drawerError.value=stickerError(e) }
}
async function createOfficial() {
  try { const value=await stickerApi.createOfficial(); await router.push({ name: 'StickerStudio', params: { id: value.pack.id } }) }
  catch(e) { error.value=stickerError(e) }
}
async function showImports() {
  try { imports.value=await stickerApi.imports(); importOpen.value=true } catch(e) { error.value=stickerError(e) }
}
async function importSource(key:string) {
  busy.value=true
  try { const value=await stickerApi.importPack(key); await router.push({ name: 'StickerStudio', params: { id: value.pack.id } }) }
  catch(e) { error.value=stickerError(e); importOpen.value=false } finally { busy.value=false }
}
function showReport(entry:StickerReport) { report.value=entry; reportOpen.value=true; note.value=''; drawerError.value='' }
async function resolveReport() {
  if (!report.value) return
  busy.value=true
  try {
    await stickerApi.resolveReport(report.value.id,note.value); reportOpen.value=false
    ElMessage.success('举报已处理'); await load()
  } catch(e) {drawerError.value=stickerError(e)} finally {busy.value=false}
}
async function assetAction(id:number,blocked:boolean) {
  busy.value=true
  try {
    await stickerApi.moderateAsset(id,blocked,note.value)
    store.change++; ElMessage.success(blocked?'贴纸已停用':'贴纸已恢复')
    if (detail.value && drawer.value) await fetchDetail(detail.value.pack.id,detail.value.version.id)
  } catch(e) {drawerError.value=stickerError(e)} finally {busy.value=false}
}
async function loadGrants() {
  if (!grantUser.value) return
  const id=grantUser.value
  try { grants.value=await stickerApi.grants(id); loadedGrant.value=id } catch(e) { error.value=stickerError(e) }
}
async function toggleGrant(permission:string,enabled:boolean) {
  if (!grantUser.value) return
  busy.value=true
  try { await stickerApi.grant(grantUser.value,'sticker:'+permission,enabled); await loadGrants() }
  catch(e) { error.value=stickerError(e) } finally { busy.value=false }
}
</script>

<style scoped>
.queue { padding:0; }
.queue-tools { padding:10px; display:flex; flex-wrap:wrap; justify-content:space-between; gap:8px; }
.queue-tools .el-input { width:min(240px,100%); }
.record { display:flex; justify-content:space-between; align-items:center; gap:10px; padding:10px; border-bottom:1px solid var(--el-border-color-light); overflow-wrap:anywhere; }
.record p { margin:5px 0; color:var(--text-secondary,#6b7280); }
.more { margin:12px; }
.drawer-title { margin-top:0; }
.drawer-title .el-select { width:142px; }
.review-grid { padding:7px; border-radius:9px; }
.sticker-preview-dark .sticker-tile { background:#36304e; color:#fff; }
.selected-art { display:flex; align-items:center; flex-wrap:wrap; gap:8px; margin-top:9px; }
.selected-art .sticker-image { width:78px; height:78px; }
.evidence { margin:13px 0; overflow-wrap:anywhere; }
.evidence .sticker-image { width:100%; max-width:350px; aspect-ratio:1; }
.admin-footer { justify-content:flex-end; }
.grants { padding:12px; }
.grants .el-input-number { margin-right:8px; }
.report-art { width:125px; height:125px; border-radius:10px; display:block; margin:10px 0; }
</style>

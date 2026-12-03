'use strict';

const $ = (selector, base = document) => base.querySelector(selector);
const ui = { view: 'market', category: '全部', query: '', order: '精选', chat: '设计协作群', tab: 'recent', draft: {}, picker: false, admin: 'pending', focus: null };
const dialog = $('#overlay');
const categories = ['全部', '动物萌宠', '日常生活', '情绪表达', '社区创作'];
const statusNames = { draft: '草稿', pending: '待审核', changes: '需修改', approved: '待发布', live: '已上架', unlisted: '已下架', blocked: '违规停用' };
const tone = { pending: 'amber', changes: 'rose', approved: 'violet', live: 'green', blocked: 'rose' };
const palette = ['lilac', 'mint', 'peach', 'sky'];
const esc = (value = '') => String(value).replace(/[&<>"']/g, ch => ({ '&':'&amp;', '<':'&lt;', '>':'&gt;', '"':'&quot;', "'":'&#39;' })[ch]);
const icon = (name, size = 20) => '<span aria-hidden="true" class="icon" style="width:'+size+'px;height:'+size+'px">'+(window.stickerIcons[name] || '')+'</span>';
const btn = (name, label, options = {}) => '<button type="button" class="'+(options.class || 'button')+'" data-action="'+name+'"'+(options.id != null ? ' data-id="'+esc(options.id)+'"' : '')+(options.disabled ? ' disabled' : '')+(options.title ? ' title="'+esc(options.title)+'" aria-label="'+esc(options.title)+'"' : '')+'>'+(options.icon ? icon(options.icon, options.size || 18) : '')+label+'</button>';
const im = (item, cls = '') => item ? '<img draggable="false" class="'+cls+'" src="'+esc(item.src)+'" alt="'+esc(item.label)+'">' : '';
const id = () => crypto.randomUUID?.() || String(Date.now())+'-'+Math.random().toString(16).slice(2);
const now = () => new Intl.DateTimeFormat('zh-CN', { timeZone:'Asia/Shanghai', dateStyle:'short', timeStyle:'short' }).format(new Date());
const sticker = (asset, label) => ({ id:asset, src:'assets/'+asset+'.png', label });
const cat = [['cat','你好呀'],['cat-smile','开心'],['cat-laugh','笑出眼泪'],['cat-love','喜欢你'],['cat-grin','好耶'],['cat-angry','生气'],['cat-cry','委屈'],['cat-tired','累了'],['cat-smirk','懂了']];
const coffee = [['coffee','喝杯咖啡'],['boba','来杯奶茶'],['cake','吃点甜的'],['cookie','给你饼干'],['donut','甜甜圈'],['croissant','早餐时间'],['tea','请喝茶'],['drink','干杯']];
const forest = [['rabbit','早上好'],['fox','让我想想'],['bear','抱抱'],['panda','慢慢来'],['koala','想睡觉'],['hamster','收到'],['dog','在呢'],['frog','下雨啦']];
const mood = [['party','庆祝'],['like','很棒'],['love','喜欢'],['clap','鼓掌'],['laugh','太好笑了'],['cool','酷'],['salute','收到'],['wave','嗨']];
const celebration = [['popper','开工大吉'],['sparkles','闪闪发光'],['rocket','出发'],['clap','掌声'],['confetti','撒花'],['like','点赞'],['party','庆祝'],['wave','回见']];
function pack(key, title, category, description, source, author, color, items, extra = {}) {
  return { id:key, title, category, description, source, author, color, items:items.map(([a,b]) => sticker(a,b)), cover:items[0][0], status:'live', version:1, rights:true, note:'', date:'2026/12/02', ...extra };
}
const initial = () => ({
  installed:['coffee'], personal:[], recent:[], reports:[], notices:[],
  packs:[
    pack('cat','喵星人今天','动物萌宠','有点皮，有点甜。让这群表情丰富的小猫替你把话说完。','开源精选','无界表情 · Fluent Emoji','lilac',cat,{ featured:true, count:1860 }),
    pack('coffee','午后茶歇','日常生活','咖啡、奶茶和一块蛋糕。忙完这一阵，先休息五分钟。','开源精选','无界表情 · Fluent Emoji','mint',coffee,{ count:896 }),
    pack('forest','森林来信','动物萌宠','小兔、狐狸和它们的朋友，每天都带来一点好心情。','开源精选','无界表情 · Fluent Emoji','peach',forest,{ count:624 }),
    pack('mood','今天也有情绪','情绪表达','开心、鼓掌、敬礼和一句轻松的你好。','开源精选','无界表情 · Fluent Emoji','sky',mood,{ count:431 }),
    pack('party','开工快乐','社区创作','给协作群准备的一套开工和庆祝表情。','社区投稿','林夏','peach',celebration,{ status:'pending', owned:true, date:'2026/12/02 10:20' }),
    pack('cheer','给你一点掌声','情绪表达','为每一点进步鼓掌。','社区投稿','陈一','sky',mood,{ status:'approved', date:'2026/12/02 09:45' }),
    pack('weekend','周末补给站','日常生活','给周末安排热饮和甜点。','社区投稿','林夏','mint',coffee,{ status:'changes', owned:true, note:'请补充素材来源与许可说明，确认公开署名方式。', date:'2026/12/01 16:40' })
  ],
  messages:{
   '设计协作群':[{kind:'text', text:'新版表情面板可以体验啦，大家一起试试。', author:'许知远', time:'10:24'},{kind:'text', text:'好呀，有喜欢的套装可以直接加到聊天里。', author:'陈一', time:'10:25'},{kind:'sticker', item:sticker('cat-love','喜欢你'), pack:'cat', author:'陈一', time:'10:25'}],
   '许知远':[{kind:'text',text:'下次评审也一起看看自制贴纸的效果。',author:'许知远',time:'09:40'}],
   '传给自己':[{kind:'text',text:'这里可以试发贴纸。',author:'林夏',time:'09:12',mine:true}]
  }, log:[]
});
let state = initial(), db, storageQueue = Promise.resolve(), statusTimer;
const getPack = key => state.packs.find(p => p.id === key);
const cover = p => p.items.find(i => i.id === p.cover) || p.items[0];
const fileInput = (field, multiple = false) => '<input data-field="'+field+'" type="file" accept="image/png,image/jpeg,image/webp" '+(multiple ? 'multiple ' : '')+'class="visually-hidden">';
const empty = (glyph, title, desc, action = '') => '<div class="empty">'+icon(glyph,32)+'<strong>'+title+'</strong><p>'+desc+'</p>'+action+'</div>';
const badge = (label, color = '') => '<span class="badge '+color+'">'+esc(label)+'</span>';
const pill = p => badge(statusNames[p.status], tone[p.status] || '');
const visibility = p => p?.serving || (['live','unlisted','blocked'].includes(p?.status) ? p.status : 'hidden');
const currentItems = p => p.liveItems || p.items;
const publicPack = p => p.liveSnapshot ? { ...p, ...p.liveSnapshot, items:p.liveItems } : p;
function loadDB() {
  return new Promise(resolve => {
    try {
      const req = indexedDB.open('wujie-sticker-prototype-1', 1);
      req.onupgradeneeded = () => req.result.createObjectStore('demo');
      req.onerror = () => resolve();
      req.onblocked = () => resolve();
      req.onsuccess = () => {
        db = req.result;
        const read = db.transaction('demo').objectStore('demo').get('state');
        read.onsuccess = () => { if (read.result) state = read.result; resolve(); };
        read.onerror = () => resolve();
      };
    } catch { resolve(); }
  });
}
function save() {
  if (!db) return;
  const snapshot = structuredClone(state);
  storageQueue = storageQueue.then(() => new Promise(resolve => {
    const tx = db.transaction('demo','readwrite');
    tx.objectStore('demo').put(snapshot, 'state');
    tx.oncomplete = resolve;
    tx.onabort = () => { toast('本地保存失败，本次会话仍可继续体验'); resolve(); };
  })).catch(() => toast('本地保存失败，本次会话仍可继续体验'));
}
function toast(text) {
  const el = $('#toast');
  el.innerHTML = icon('circle-check',19)+'<span>'+esc(text)+'</span>';
  el.classList.add('visible');
  clearTimeout(statusTimer);
  statusTimer = setTimeout(() => el.classList.remove('visible'), 3200);
}
function nav(view) {
  if (dialog.open) dialog.close();
  ui.view = view; ui.edit = null; ui.picker = false; ui.pickerQuery='';
  render();
  $('.workspace')?.scrollTo(0,0);
}
function rail() {
  const views = [['chat','messages-square','消息'],['market','store','表情商城'],['studio','palette','创作台'],['admin','shield-check','管理后台']];
  return '<aside class="rail"><div class="brand" aria-label="无界 IM">'+icon('orbit',27)+'</div><nav aria-label="主导航">'+views.map(([v,i,l])=>btn('nav', '<span>'+l+'</span>',{id:v,icon:i,class:'rail-button '+(ui.view===v?'selected':'')})).join('')+'</nav><div class="rail-foot">'+btn('notices','',{icon:'bell',class:'rail-bell',title:'作品通知'})+'<div class="avatar self" title="林夏">林</div></div></aside>';
}
function header(section, tail = '') {
  return '<header class="top"><div class="crumb"><span>无界 IM</span>'+icon('chevron-right',15)+'<b>'+section+'</b></div><div class="top-right">'+tail+badge('交互原型')+'</div></header>';
}
function render() {
  const section = {market:marketPage, chat:chatPage, studio:studioPage, admin:adminPage}[ui.view];
  $('#app').innerHTML = rail()+'<main class="workspace">'+section()+'</main>';
  if (ui.view === 'chat') scrollChat();
}
function marketPage() {
  return header('表情商城')+'<div class="content market"><div class="titlebar"><div><h1>表情商城</h1><p>收藏喜欢的表情，让聊天多一点意思。</p></div><div class="actions">'+btn('library','我的表情',{icon:'bookmark'})+btn('nav','创作表情',{id:'studio',class:'button primary',icon:'plus'})+'</div></div>'+
    '<div class="filters market-filters"><div class="segmented" aria-label="商城分类">'+categories.map(c=>btn('category',c,{id:c,class:'segment '+(c===ui.category?'active':'')})).join('')+'</div><label class="search">'+icon('search',18)+'<input id="market-search" type="search" aria-label="搜索表情套装" placeholder="搜索套装或作者" value="'+esc(ui.query)+'"></label></div><div id="market-results">'+marketResults()+'</div></div>';
}
function marketResults() {
  const list = state.packs.filter(p=>visibility(p)==='live').map(publicPack);
  const q = ui.query.trim().toLowerCase();
  const selected = list.filter(p=>(ui.category==='全部'||p.category===ui.category||ui.category==='社区创作'&&p.source==='社区投稿')&&(!q||[p.title,p.author,p.description,...p.items.map(i=>i.label)].some(s=>s.toLowerCase().includes(q))));
  if (ui.order==='最新') selected.sort((a,b)=>(b.published||0)-(a.published||0));
  const featured = ui.category==='全部'&&!q&&ui.order==='精选' ? selected.find(p=>p.featured) : null;
  const cards = selected.filter(p=>p.id!==featured?.id);
  return (featured ? hero(featured) : '')+'<div class="section-title"><div><h2>'+(featured?'发现更多':q?'搜索结果':ui.category==='全部'?'全部套装':esc(ui.category))+'</h2><span>'+selected.length+' 套表情</span></div><div class="segmented compact">'+['精选','最新'].map(x=>btn('order',x,{id:x,class:'segment '+(x===ui.order?'active':'')})).join('')+'</div></div>'+(cards.length?'<div class="pack-grid">'+cards.map(card).join('')+'</div>':featured?'':empty('search','没有找到表情套装','试试套装名称、作者或其他分类。',btn('clear-search','清除筛选')));
}
function hero(p) {
  return '<section class="hero '+p.color+'"><div class="hero-copy">'+badge('精选套装','white')+'<h2>'+esc(p.title)+'</h2><p>'+esc(p.description)+'</p><div class="hero-meta">'+esc(p.author)+' <span>·</span> '+p.items.length+' 张</div><div class="actions">'+btn('details','查看套装',{id:p.id,class:'button primary',icon:'arrow-up-right'})+installButton(p)+'</div></div><div class="hero-art" aria-hidden="true">'+[p.items[1],cover(p),p.items[3]].map((s,i)=>'<div class="art-chip chip-'+i+'">'+im(s)+'</div>').join('')+'<span class="orbit-line one"></span><span class="orbit-line two"></span></div></section>';
}
function card(p) {
  const tiles = [cover(p),...p.items.filter(i=>i.id!==cover(p)?.id)].slice(0,3);
  return '<article class="pack-card"><button type="button" class="card-art '+p.color+'" data-action="details" data-id="'+esc(p.id)+'" aria-label="查看'+esc(p.title)+'">'+tiles.map(imItem=>im(imItem)).join('')+'<span>'+esc(p.category)+'</span></button><div class="card-body"><div class="card-row">'+btn('details',esc(p.title),{id:p.id,class:'text-button card-name'})+installButton(p,true)+'</div><div class="card-meta">'+esc(p.author)+' <span>·</span> '+p.items.length+' 张</div><p>'+esc(p.description)+'</p></div></article>';
}
function installButton(p, compact = false) {
  return state.installed.includes(p.id) ? btn('use-pack',compact?'已添加':'去聊天使用',{id:p.id,icon:'check',class:'button '+(compact?'small added':'')}) :
    btn('install',compact?'添加':'添加表情',{id:p.id,icon:'plus',class:'button '+(compact?'small soft':''),disabled:visibility(p)!=='live'});
}
function showDialog(body, kind = '', keep = false) {
  if (!dialog.open) {
    ui.focus = document.activeElement;
    dialog.className = kind;
    dialog.innerHTML = body;
    dialog.showModal();
  } else {
    const previousScroll=keep ? $('.dialog-body',dialog)?.scrollTop || 0 : 0;
    dialog.className = kind;
    dialog.innerHTML = body;
    $('.dialog-body',dialog)?.scrollTo(0,previousScroll);
  }
}
function dialogHeader(title, subtitle = '', glyph = 'sticker') {
  return '<header class="dialog-head"><div class="dialog-mark">'+icon(glyph,22)+'</div><div><h2 id="dialog-title">'+title+'</h2>'+(subtitle?'<p>'+subtitle+'</p>':'')+'</div>'+btn('close','',{icon:'x',class:'icon-button dialog-close',title:'关闭'})+'</header>';
}
dialog.addEventListener('close', () => {
  if (dialog.open) return;
  ui.dialog = '';
  if (ui.focus?.isConnected) ui.focus.focus();
});
function details(key, keep = false) {
  const original = getPack(key);
  if (!original) return;
  const p = publicPack(original);
  ui.dialog = 'details'; ui.details = key;
  const available = visibility(p)==='live';
  const allowed = available||visibility(p)==='unlisted'&&state.installed.includes(key);
  const preview = ui.preview;
  const image = p.items.find(i=>i.id===preview)||cover(p);
  showDialog(dialogHeader(esc(p.title),esc(p.author)+' · v'+(p.releasedVersion||p.version), 'package')+
    '<div class="dialog-body">'+(allowed ?
      '<div class="detail-banner '+p.color+(ui.dark?' dark-preview':'')+'">'+im(image)+'<div><strong>'+esc(image?.label||'套装预览')+'</strong><span>贴纸预览</span></div>'+btn('theme','',{icon:ui.dark?'sun':'moon',class:'icon-button',title:ui.dark?'切换浅色背景':'切换深色背景'})+'</div>'+
      '<div class="detail-info"><p>'+esc(p.description)+'</p>'+badge(p.source)+badge(p.category)+'</div><div class="section-title"><h3>全部表情</h3><span>'+p.items.length+' 张</span></div><div class="sticker-grid">'+p.items.map(i=>btn('preview',im(i)+'<span>'+esc(i.label)+'</span>',{id:i.id,class:'sticker-cell '+(image?.id===i.id?'chosen':'')})).join('')+'</div>'
      : empty('package-x',visibility(p)==='blocked'?'该套装已停用':'该套装暂不可添加','公开预览暂不可用。'))+
    (p.source==='开源精选'||p.license?.includes('Microsoft Fluent Emoji')?'<p class="licence">素材 © Microsoft · Fluent Emoji · <a target="_blank" rel="noopener" href="https://github.com/microsoft/fluentui-emoji/blob/1ffb34c752ecf5d402f04cfb4b392c77f57c54bc/LICENSE">MIT 许可</a></p>':'')+'</div><footer class="dialog-foot">'+(allowed?btn('report','举报',{id:key,class:'button subtle',icon:'flag'}):'')+ (allowed?installButton(p):btn('close','关闭'))+'</footer>', 'drawer',keep);
}
function library() {
  ui.dialog = 'library';
  const list = state.installed.map(getPack).filter(Boolean);
  showDialog(dialogHeader('我的表情','已添加套装 · '+list.length+' 套','bookmark')+'<div class="dialog-body"><div class="section-title"><h3>已添加套装</h3></div>'+
  (list.length?list.map((p,i)=>'<div class="library-row"><div class="mini-cover '+p.color+'">'+im(cover(publicPack(p)))+'</div><div class="row-label"><strong>'+esc(publicPack(p).title)+'</strong><small>'+esc(statusNames[visibility(p)]||statusNames[p.status])+'</small></div>'+btn('move-pack','',{id:p.id,icon:'arrow-up',class:'icon-button',title:'向前移动',disabled:i===0})+btn('remove-pack','移除',{id:p.id,class:'button small'})+'</div>').join(''):empty('bookmark','还没有添加套装','从商城选择喜欢的表情。'))+
  '<div class="section-title"><h3>自用贴纸</h3>'+btn('personal','添加贴纸',{icon:'plus',class:'button small'})+'</div>'+
  (state.personal.length?state.personal.map(i=>'<div class="library-row"><div class="mini-cover lilac">'+im(i)+'</div><div class="row-label"><strong>'+esc(i.label)+'</strong><small>仅本人可选用</small></div>'+btn('personal','编辑',{id:i.id,class:'button small'})+btn('remove-personal','删除',{id:i.id,class:'button small'})+'</div>').join(''):empty('images','还没有自用贴纸','上传照片即可制作。'))+'</div>', 'drawer');
}
const chats = [['设计协作群','设计','violet','陈一：［贴纸］ 喜欢你'],['许知远','许','green','下次评审也一起看看'],['传给自己','林','blue','这里可以试发贴纸']];
const personAvatar = (person, cls = '') => '<div class="avatar '+cls+'">'+esc(person.slice(0,1))+'</div>';
function chatPage() {
  const current = chats.find(x=>x[0]===ui.chat);
  return header('消息')+'<div class="chat-layout"><aside class="chat-list"><h2>消息</h2><div class="chat-label">最近会话</div>'+chats.map(([name,label,color,subtitle])=>btn('chat', '<span class="avatar '+color+'">'+label+'</span><span><strong>'+name+'</strong><small>'+subtitle+'</small></span>',{id:name,class:'conversation '+(name===ui.chat?'selected':'')})).join('')+'</aside>'+
  '<section class="chat-window"><header class="chat-head"><div class="avatar '+current[2]+'">'+current[1]+'</div><div><h1>'+ui.chat+'</h1><p>'+(ui.chat==='设计协作群'?'6 位成员':ui.chat==='传给自己'?'仅自己可见':'在线')+'</p></div>'+btn('nav','表情商城',{id:'market',class:'button small',icon:'store'})+'</header><div class="thread" id="thread"><div class="chat-date">今天</div>'+state.messages[ui.chat].map(message).join('')+'</div>'+
  '<div class="composer">'+(ui.picker?picker():'')+'<div class="compose-tools">'+btn('toggle-picker','',{icon:'smile',class:'icon-button '+(ui.picker?'active':''),title:'打开表情面板'})+'</div><textarea id="chat-text" aria-label="输入消息" placeholder="输入消息…">'+esc(ui.draft[ui.chat]||'')+'</textarea><div class="compose-foot"><small>Enter 发送 · Shift + Enter 换行</small>'+btn('send-text','发送',{class:'button primary small',icon:'send'})+'</div></div></section></div>';
}
function message(m) {
  const p = m.pack ? getPack(m.pack) : null;
  const content = m.kind==='text'?'<div class="bubble">'+esc(m.text)+'</div>':visibility(p)==='blocked'?'<div class="bubble muted">该贴纸暂不可显示</div>':
    p?btn('details',im(m.item),{id:m.pack,class:'chat-sticker',title:'查看贴纸来源 · '+m.item.label}):'<div class="chat-sticker standalone">'+im(m.item)+'<small>个人贴纸</small></div>';
  return '<article class="message '+(m.mine?'mine':'')+'">'+personAvatar(m.author,m.mine?'self':'neutral')+'<div><div class="message-meta">'+esc(m.author)+' · '+m.time+'</div>'+content+'</div></article>';
}
function pickerItems() {
  const p=getPack(ui.tab);
  const matches = item => item.label.includes((ui.pickerQuery||'').trim());
  if (ui.tab==='recent') return state.recent.filter(r=>(!r.pack||visibility(getPack(r.pack))!=='blocked')&&matches(r.item));
  return (ui.tab==='personal' ? state.personal : p ? currentItems(p) : []).filter(matches).map(item=>({item,pack:p?.id}));
}
function pickerCells() {
  const items = pickerItems();
  if (!items.length) {
    return ui.pickerQuery?.trim() ? empty('search','没有匹配的贴纸','换个关键词试试。') : empty('sticker',ui.tab==='personal'?'还没有个人贴纸':'还没有最近发送的贴纸',ui.tab==='personal'?'上传图片，制作一张自己的贴纸。':'从已添加套装选择一张试试。');
  }
  return '<div class="sticker-grid">'+items.map(({item},index)=>btn('send-sticker',im(item),{id:index,class:'sticker-cell',title:'发送贴纸 · '+item.label})).join('')+'</div>';
}
function picker() {
  const installed = state.installed.map(getPack).filter(p=>p&&visibility(p)!=='blocked');
  const p = getPack(ui.tab);
  const all = [['recent','history','最近使用'],['personal','heart','我的贴纸'],['emoji','smile','文字表情']];
  const emojis = ['😀','😊','😂','🥹','😎','🤔','😭','😴','👏','🙌','👍','❤️','✨','🎉','☕','🌈'];
  return '<section class="picker" aria-label="表情面板"><div class="picker-head"><strong>表情</strong>'+btn('nav','商城',{id:'market',class:'button small soft',icon:'store'})+'</div><div class="picker-tabs">'+all.map(([key,glyph,title])=>btn('picker-tab','',{id:key,icon:glyph,class:'icon-button '+(ui.tab===key?'active':''),title})).join('')+installed.map(pack=>btn('picker-tab',im(cover(publicPack(pack))),{id:pack.id,class:'icon-button pack-tab '+(ui.tab===pack.id?'active':''),title:publicPack(pack).title})).join('')+'</div><div class="picker-body"><div class="section-title"><h3>'+esc(all.find(x=>x[0]===ui.tab)?.[2]||publicPack(p).title)+'</h3>'+(ui.tab==='personal'?btn('personal','制作贴纸',{icon:'plus',class:'button small'}):'')+'</div>'+
  (ui.tab==='emoji'?'<div class="emoji-grid">'+emojis.map(e=>btn('emoji',e,{id:e,class:'emoji-button'})).join('')+'</div>':'<label class="search picker-search">'+icon('search',15)+'<input id="picker-search" aria-label="搜索当前贴纸" placeholder="搜索当前贴纸" value="'+esc(ui.pickerQuery||'')+'"></label><div id="picker-cells">'+pickerCells()+'</div>')+'</div></section>';
}
function scrollChat() { const node = $('#thread'); if (node) node.scrollTop = node.scrollHeight; }
function addMessage(message) {
  state.messages[ui.chat].push({ ...message, author:'林夏', mine:true, time:new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',hour:'2-digit',minute:'2-digit'}).format(new Date()) });
  ui.picker=false; save(); render();
}
function sendText() {
  const value=(ui.draft[ui.chat]||'').trim();
  if (!value) return;
  ui.draft[ui.chat]=''; addMessage({kind:'text',text:value}); $('#chat-text')?.focus();
}
function personal(key) {
  ui.dialog='personal';
  const item=state.personal.find(i=>i.id===key);
  if (!ui.personal || ui.personal.key!==key) ui.personal={key,src:item?.src || '', label:item?.label || '', caption:'', crop:'适配'};
  const p=ui.personal;
  showDialog(dialogHeader(item?'编辑自用贴纸':'制作自用贴纸','保存后可从聊天表情面板发送','image-plus')+'<div class="dialog-body"><div class="personal-preview '+(ui.dark?'dark-preview':'')+'">'+(p.src?'<img src="'+esc(p.src)+'" alt="自用贴纸预览" class="'+(p.crop==='填满'?'crop':'')+'">'+(p.caption?'<b>'+esc(p.caption)+'</b>':''):icon('image-plus',38))+btn('personal-theme','',{icon:ui.dark?'sun':'moon',class:'icon-button',title:'切换预览背景'})+'</div>'+
  '<div class="actions">'+btn('choose-file',p.src?'更换图片':'选择图片',{id:'personal-file',icon:'upload'})+fileInput('personal-file')+badge('PNG / JPG / WebP · ≤ 2 MiB')+'</div><label class="field">贴纸名称<input data-field="personal-name" maxlength="16" placeholder="例如：今天开心" value="'+esc(p.label)+'"></label><label class="field">叠加文字<input data-field="caption" maxlength="12" placeholder="可选，最多 12 字" value="'+esc(p.caption)+'"></label><label class="field">画布适配<select data-field="crop"><option'+(p.crop==='适配'?' selected':'')+'>适配</option><option'+(p.crop==='填满'?' selected':'')+'>填满</option></select></label><p id="personal-error" class="error" role="alert"></p></div><footer class="dialog-foot">'+btn('close','取消')+btn('save-personal','保存到我的贴纸',{class:'button primary',icon:'check'})+'</footer>', 'drawer');
}
function works() { return state.packs.filter(p=>p.owned||p.managed); }
function studioPage() {
  if (ui.edit) return studioEdit(getPack(ui.edit));
  const items=works();
  return header('创作台')+'<div class="content"><div class="titlebar"><div><h1>创作台</h1><p>制作自用贴纸，或把一整套作品投稿到表情商城。</p></div>'+btn('new-work','新建套装',{class:'button primary',icon:'plus'})+'</div>'+
  '<div class="studio-banner"><div class="studio-icon">'+icon('shapes',35)+'</div><div><h2>从一张贴纸开始</h2><p>上传照片制作自用贴纸，或在套装编辑器里整理 8–24 张素材。</p></div>'+btn('personal','制作自用贴纸',{icon:'image-plus'})+'</div>'+
  '<div class="section-title"><div><h2>我的作品</h2><span>'+items.length+' 件</span></div></div><div class="work-grid">'+items.map(p=>'<article class="work-card"><div class="mini-cover '+p.color+'">'+im(cover(p))+'</div><div class="row-label"><strong>'+esc(p.title||'未命名套装')+'</strong><small>v'+p.version+' · '+p.items.length+' 张 · '+esc(p.date)+'</small></div>'+pill(p)+(p.note?'<p class="work-note">'+icon('message-square',15)+esc(p.note)+'</p>':'')+'<div class="work-actions">'+btn('edit-work',p.status==='draft'?'继续编辑':p.status==='changes'?'修订作品':p.status==='live'||p.status==='unlisted'?'管理版本':'查看进度',{id:p.id,class:'button small',icon:'arrow-up-right'})+'</div></article>').join('')+'</div></div>';
}
const editable = p => ['draft','changes'].includes(p.status);
function studioEdit(p) {
  const editing=editable(p), disable=editing?'':' disabled';
  return header('创作台',btn('work-list','返回作品',{icon:'arrow-left',class:'button small'}))+'<div class="content editor"><div class="titlebar"><div><h1>'+esc(p.title||'新建表情套装')+'</h1><p>版本 '+p.version+' · '+(editing?'内容会保存到本地原型':'查看素材和投稿状态')+'</p></div><div class="actions">'+pill(p)+btn('work-preview','商城预览',{id:p.id,icon:'eye'})+(editing?btn('submit','提交审核',{id:p.id,class:'button primary',icon:'send'}):p.status==='pending'?btn('withdraw','撤回投稿',{id:p.id,icon:'undo-2'}):['live','unlisted'].includes(p.status)?btn('new-version','新建修订版',{id:p.id,class:'button primary',icon:'plus'}):'')+'</div></div>'+
  (p.note?'<div class="callout">'+icon('message-square',18)+'<div><strong>审核意见</strong><p>'+esc(p.note)+'</p></div></div>':'')+
  '<div class="editor-grid"><section class="paper"><div class="paper-header"><div><h2>贴纸素材</h2><p>8–24 张 · PNG / JPG / WebP · 单张 ≤ 2 MiB</p></div>'+badge(p.items.length+' / 24','violet')+'</div>'+
  (editing?'<div class="drop-area" data-drop="work">'+icon('cloud-upload',27)+'<strong>拖拽图片到这里</strong><div class="actions">'+btn('choose-file','选择图片',{id:'work-file',icon:'upload',class:'button small'})+btn('pick-personal','选择自用贴纸',{icon:'heart',class:'button small'})+btn('sample','载入演示素材',{id:p.id,class:'button small soft',disabled:!!p.items.length})+'</div>'+fileInput('work-file',true)+'</div>':'')+
  '<div class="editor-assets">'+p.items.map((i,n)=>'<article class="editor-asset"'+(editing?' data-sort-item="'+esc(i.id)+'"':'')+'><div '+(editing?'draggable="true" ':'')+'class="asset-img '+p.color+'">'+im(i)+(p.cover===i.id?badge('封面','white'):'')+'</div><label class="visually-hidden" for="item-'+n+'">贴纸 '+(n+1)+' 名称</label><input id="item-'+n+'" data-field="item-title" data-id="'+esc(i.id)+'" value="'+esc(i.label)+'" maxlength="16"'+disable+'>'+(editing?'<div class="asset-actions">'+btn('move-item','',{id:i.id,icon:'arrow-left',class:'icon-button',title:'向前移动贴纸',disabled:n===0})+btn('cover','',{id:i.id,icon:'star',class:'icon-button '+(p.cover===i.id?'active':''),title:'设为封面'})+btn('remove-item','',{id:i.id,icon:'trash-2',class:'icon-button',title:'删除贴纸'})+'</div>':'')+'</article>').join('')+'</div></section>'+
  '<section class="paper metadata"><div class="paper-header"><div><h2>套装信息</h2><p>发布后会展示在商城详情。</p></div></div><label class="field">套装名称<input data-field="title" maxlength="24" placeholder="为你的套装起个名字" value="'+esc(p.title)+'"'+disable+'></label><label class="field">作品介绍<textarea data-field="description" maxlength="120" placeholder="聊聊这套表情的灵感"'+disable+'>'+esc(p.description)+'</textarea></label><label class="field">商城分类<select data-field="category"'+disable+'>'+categories.slice(1).map(c=>'<option'+(c===p.category?' selected':'')+'>'+c+'</option>').join('')+'</select></label><label class="field">作者署名<input data-field="author" maxlength="24" value="'+esc(p.author)+'"'+disable+'></label>'+
  (p.managed?'<label class="field">素材来源<select data-field="source"'+disable+'>'+['官方自制','开源精选'].map(c=>'<option'+(c===p.source?' selected':'')+'>'+c+'</option>').join('')+'</select></label>':'')+
  '<label class="field">来源与许可<textarea data-field="license" placeholder="非原创素材请填写来源及许可" maxlength="300"'+disable+'>'+esc(p.license||'')+'</textarea></label><label class="check"><input data-field="rights" type="checkbox"'+(p.rights?' checked':'')+disable+'>我拥有原创权利或已取得公开传播授权。</label><p class="error" id="work-error" role="alert"></p></section></div></div>';
}
function newWork(managed = false) {
  const p={ id:id(), title:'', description:'', category:'社区创作', source:managed?'官方自制':'社区投稿', author:managed?'无界表情':'林夏', items:[], cover:null, status:'draft', version:1, date:now(), note:'', color:palette[state.packs.length%4], owned:!managed, managed };
  state.packs.push(p); save(); ui.view='studio'; ui.edit=p.id; render();
}
function previewWork(key) {
  const p=getPack(key); ui.dialog='work-preview';
  showDialog(dialogHeader(esc(p.title||'未命名套装'),esc(p.author)+' · 商城预览','eye')+'<div class="dialog-body"><div class="detail-banner '+p.color+'">'+im(cover(p))+'<div><strong>'+esc(p.title||'未命名表情')+'</strong><span>'+esc(p.description||'尚未填写介绍')+'</span></div></div>'+badge(p.category)+'<div class="section-title"><h3>全部表情</h3><span>'+p.items.length+' 张</span></div><div class="sticker-grid">'+p.items.map(i=>'<div class="sticker-cell">'+im(i)+'<span>'+esc(i.label)+'</span></div>').join('')+'</div></div><footer class="dialog-foot">'+btn('close','返回编辑',{class:'button primary'})+'</footer>', 'drawer');
}
const adminTabs = [['pending','待审核'],['approved','待发布'],['live','已上架'],['unlisted','已下架'],['blocked','违规停用'],['reports','举报'],['log','操作记录']];
function adminPage() {
  const stats = [['pending','clipboard-list','待审核','amber'],['approved','package-check','待发布','violet'],['live','store','已上架','green']];
  const group = key => state.packs.filter(p=>['live','unlisted','blocked'].includes(key)?visibility(p)===key:p.status===key);
  const q=(ui.adminQuery||'').trim().toLowerCase();
  const rows=group(ui.admin).filter(p=>[p.title,p.author,p.source].some(s=>s.toLowerCase().includes(q)));
  return header('管理后台',badge('运营演示','violet'))+'<div class="content admin"><div class="titlebar"><div><h1>表情管理</h1><p>处理创作者投稿，维护上架套装和举报。</p></div>'+btn('official','新建官方套装',{icon:'plus',class:'button primary'})+'</div>'+
  '<div class="stats">'+stats.map(([key,glyph,label,color])=>btn('admin-tab','<span class="stats-icon '+color+'">'+icon(glyph,21)+'</span><span><small>'+label+'</small><strong>'+group(key).length+'</strong></span>',{id:key,class:'stat'})).join('')+'</div>'+
  '<section class="paper admin-paper"><div class="admin-tools"><nav class="admin-tabs" aria-label="管理筛选">'+adminTabs.map(([key,label])=>btn('admin-tab',label,{id:key,class:'admin-tab '+(ui.admin===key?'active':'')})).join('')+'</nav>'+(!['reports','log'].includes(ui.admin)?'<form id="admin-search" class="search">'+icon('search',17)+'<input aria-label="搜索管理套装" placeholder="套装、作者或来源" name="query" value="'+esc(ui.adminQuery||'')+'">'+btn('admin-search','搜索',{class:'button small soft'})+'</form>':'')+'</div>'+
  (ui.admin==='reports'?renderReports():ui.admin==='log'?renderLog():rows.length?'<div class="table-scroll"><table><thead><tr><th>套装</th><th>来源</th><th>状态</th><th>更新时间</th><th>操作</th></tr></thead><tbody>'+rows.map(p=>'<tr><td><div class="table-pack"><div class="mini-cover '+p.color+'">'+im(cover(p))+'</div><div class="row-label"><strong>'+esc(p.title)+'</strong><small>'+esc(p.author)+' · v'+p.version+' · '+p.items.length+' 张</small></div></div></td><td>'+esc(p.source)+'</td><td>'+pill(p)+(p.serving==='live'&&p.status!=='live'?badge('旧版上架中','green'):'')+'</td><td>'+esc(p.date)+'</td><td>'+btn('review',ui.admin==='pending'?'去审核':ui.admin==='approved'?'查看并发布':'管理套装',{id:p.id,class:'button small soft'})+'</td></tr>').join('')+'</tbody></table></div>':empty('inbox','当前没有相关套装','试试其他状态，或从创作台提交一件作品。'))+'</section></div>';
}
function renderReports() {
  return state.reports.length?'<div class="records">'+state.reports.map(r=>'<div class="library-row"><div class="row-label"><strong>'+esc(getPack(r.pack)?.title||'表情套装')+' · '+esc(r.reason)+'</strong><small>'+esc(r.detail||'无附加说明')+' · '+esc(r.date)+'</small></div>'+badge(r.closed?'已处理':'待处理',r.closed?'green':'amber')+(r.closed?'':btn('resolve-report','标记已处理',{id:r.id,class:'button small'}))+'</div>').join('')+'</div>':empty('flag','还没有举报','从套装详情提交的举报会出现在这里。');
}
function renderLog() {
  return state.log.length?'<div class="records">'+state.log.map(r=>'<div class="library-row"><div class="row-label"><strong>'+esc(r.action)+' · '+esc(r.title)+'</strong><small>'+esc(r.note||'状态已更新')+'</small></div><small>'+esc(r.date)+'</small></div>').join('')+'</div>':empty('list','还没有操作记录','审核、发布和维护后会自动生成记录。');
}
function review(key) {
  const p=getPack(key); ui.dialog='review'; ui.review=key;
  const visible=visibility(p);
  const reviewing=['pending','approved'].includes(ui.admin);
  const displayed=reviewing?p:publicPack(p);
  const operational=!reviewing&&visible!=='hidden';
  showDialog(dialogHeader(esc(displayed.title),esc(displayed.author)+' · '+esc(displayed.source)+' · v'+(reviewing?p.version:p.releasedVersion||p.version),'clipboard-check')+
    '<div class="dialog-body"><div class="review-summary">'+(reviewing?pill(p):badge(statusNames[visible],tone[visible]||''))+'<span>'+esc(displayed.category)+' · '+displayed.items.length+' 张</span></div><p class="review-desc">'+esc(displayed.description)+'</p><div class="section-title"><h3>'+ (reviewing?'投稿素材':'已发布素材') +'</h3>'+btn('review-theme',ui.dark?'浅色预览':'深色预览',{id:key,icon:ui.dark?'sun':'moon',class:'button small'})+'</div>'+
    '<div class="sticker-grid review-grid '+(ui.dark?'dark-preview':'')+'">'+displayed.items.map(i=>'<div class="sticker-cell">'+im(i)+'<span>'+esc(i.label)+'</span></div>').join('')+'</div><div class="rights"><strong>来源与授权</strong><p>'+esc(displayed.license|| (displayed.source==='开源精选'?'Microsoft Fluent Emoji · MIT':'作者申报公开传播权利'))+'</p>'+badge(p.rights?'已确认权利声明':'缺少权利声明',p.rights?'green':'rose')+'</div>'+
    (p.note?'<div class="callout"><div><strong>最近处理记录</strong><p>'+esc(p.note)+'</p></div></div>':'')+
    '<label class="field">处理说明<textarea id="review-note" maxlength="200" placeholder="退回、下架、停用和恢复时必填"></textarea></label><p id="review-error" class="error" role="alert"></p></div>'+
    '<footer class="dialog-foot wrap">'+(reviewing&&p.status==='pending'?btn('transition','退回修改',{id:'changes'})+btn('transition','通过审核',{id:'approved',class:'button primary',icon:'check'}):'')+
    (reviewing&&p.status==='approved'?btn('transition','发布到商城',{id:'live',class:'button primary',icon:'upload'}):'')+
    (operational&&visible!=='blocked'?btn('feature',p.featured?'取消推荐':'设为推荐',{id:key,icon:'star'}):'')+
    (operational&&visible==='live'?btn('transition','普通下架',{id:'unlisted'}):'')+
    (operational&&visible==='unlisted'?btn('transition','重新上架',{id:'live',class:'button primary'}):'')+
    (operational&&visible!=='blocked'?btn('transition','违规停用',{id:'blocked',class:'button danger'}):'')+
    (operational&&visible==='blocked'?btn('transition','复核通过，解除停用',{id:'unlisted',class:'button primary'}):'')+'</footer>', 'drawer');
}
function transition(target) {
  const p=getPack(ui.review), note=$('#review-note').value.trim();
  const previous=visibility(p);
  const reviewing=['pending','approved'].includes(ui.admin);
  const versionInProgress=['draft','pending','approved','changes'].includes(p.status);
  if (target==='live'&&reviewing&&previous==='blocked') { displayError('review-error','该套装仍处于停用状态，请先解除停用。'); return; }
  if (['changes','unlisted','blocked'].includes(target)&&!note) { displayError('review-error','请填写处理说明。'); return; }
  if (target==='approved'&&!p.rights) { displayError('review-error','作品缺少权利声明。'); return; }
  const label = {changes:'退回修改',approved:'通过审核',live:'发布到商城',unlisted:visibility(p)==='blocked'?'解除停用':'普通下架',blocked:'违规停用'}[target];
  const canPublish = reviewing ? p.status==='approved' : previous==='unlisted';
  if (target==='live'&&!canPublish) return;
  if (target==='live') {
    if (reviewing||!p.liveSnapshot) {
      p.liveItems=structuredClone(p.items);
      p.liveSnapshot=Object.fromEntries(['title','description','author','category','source','cover','license'].map(k=>[k,p[k]]));
      if (p.releasedVersion&&p.releasedVersion!==p.version) state.recent=state.recent.filter(r=>r.pack!==p.id);
      p.releasedVersion=p.version;
    }
    p.published=Date.now();
  }
  if (['live','unlisted','blocked'].includes(target)) {
    p.serving=target;
    if (reviewing||!versionInProgress) p.status=target;
  } else p.status=target;
  p.note=note; p.date=now();
  state.log.unshift({action:label,title:p.title,note,date:p.date});
  state.notices.unshift({title:p.title,message:label+(note?' · '+note:''),date:p.date});
  ui.admin=target==='changes'?'pending':target; save(); dialog.close(); render(); toast(label+'成功');
}
function report(key) {
  ui.dialog='report';
  showDialog(dialogHeader('举报表情套装',esc(publicPack(getPack(key)).title),'flag')+'<div class="dialog-body"><label class="field">举报原因<select id="report-reason"><option>版权问题</option><option>内容违规</option><option>其他</option></select></label><label class="field">补充说明<textarea id="report-detail" maxlength="200" placeholder="说明涉及哪张贴纸或相关情况"></textarea></label></div><footer class="dialog-foot">'+btn('close','取消')+btn('submit-report','提交举报',{id:key,class:'button primary'})+'</footer>', 'drawer');
}
function notices() {
  ui.dialog='notices';
  showDialog(dialogHeader('作品通知','','bell')+'<div class="dialog-body">'+(state.notices.length?state.notices.map(n=>'<div class="library-row"><div class="row-label"><strong>'+esc(n.title)+'</strong><small>'+esc(n.message)+'</small></div><small>'+esc(n.date)+'</small></div>').join(''):empty('bell','暂时没有新通知','作品审核和发布结果会显示在这里。'))+'</div>','drawer');
}
function displayError(key, text) { const el=$('#'+key); if (el) el.textContent=text; }
function captureField(el) {
  const field=el.dataset.field;
  if (['personal-name','caption','crop'].includes(field)) {
    const prop = field==='personal-name'?'label':field;
    ui.personal[prop]=el.value;
    if (field==='caption') {
      const preview=$('.personal-preview'); let b=$('b',preview);
      if (!b && ui.personal.src) { b=document.createElement('b'); preview.append(b); }
      if (b) b.textContent=el.value;
    } else if (field==='crop') $('.personal-preview img')?.classList.toggle('crop',el.value==='填满');
    return;
  }
  const p = ui.edit && getPack(ui.edit);
  if (!p||!editable(p)||el.type==='file') return;
  if (field==='item-title') p.items.find(i=>i.id===el.dataset.id).label=el.value;
  else if (field==='rights') p.rights=el.checked;
  else p[field]=el.value;
  save();
}
function imageFrom(src) {
  return new Promise((resolve,reject) => {
    const img = new Image();
    img.onload=()=>resolve(img);
    img.onerror=()=>reject(new Error('无法解码此图片'));
    img.src=src;
  });
}
async function processImage(file, createSrc = true) {
  if (!/image\/(png|jpeg|webp)/.test(file.type)||file.size>2097152) throw new Error('需要 PNG、JPG 或 WebP，且不超过 2 MiB');
  const raw=new Uint8Array(await file.arrayBuffer());
  if (file.type==='image/png' && new TextDecoder('latin1').decode(raw).includes('acTL') || file.type==='image/webp' && raw[12]===86 && raw[13]===80 && raw[14]===56 && raw[15]===88 && (raw[20]&2)) throw new Error('请选择静态图片');
  const url=URL.createObjectURL(file);
  try {
    const img=await imageFrom(url);
    if ([img.naturalWidth,img.naturalHeight].some(n=>n<128||n>4096)) throw new Error('图片两边需为 128–4096 px');
    return createSrc ? canvasImage(img) : canvasImage(img,'适配','',false);
  } finally { URL.revokeObjectURL(url); }
}
function canvasImage(img,crop='适配',caption='',square=true) {
  const w=img.naturalWidth,h=img.naturalHeight;
  const canvas=document.createElement('canvas');
  const scale=512/(crop==='填满'?Math.min(w,h):Math.max(w,h));
  canvas.width=square?512:Math.round(w*scale); canvas.height=square?512:Math.round(h*scale);
  const ctx=canvas.getContext('2d');
  ctx.drawImage(img,(canvas.width-w*scale)/2,(canvas.height-h*scale)/2,w*scale,h*scale);
  if (caption) {
    ctx.font='700 38px sans-serif'; ctx.textAlign='center'; ctx.strokeStyle='#241e3d'; ctx.lineWidth=8; ctx.lineJoin='round'; ctx.fillStyle='white';
    ctx.strokeText(caption,256,454,455); ctx.fillText(caption,256,454,455);
  }
  return canvas.toDataURL('image/webp',.92);
}
async function addFiles(files) {
  const p=getPack(ui.edit);
  if (!p||!editable(p)||!files.length) return;
  const available=24-p.items.length;
  if (!available) { toast('套装最多包含 24 张贴纸'); return; }
  const errors=[];
  if (files.length>available) errors.push('超过 24 张的文件未加入');
  for (const file of [...files].slice(0,available)) {
    try {
      const src=await processImage(file);
      if (p.items.length>=24||!editable(p)) break;
      const item={id:id(),src,label:file.name.replace(/\.[^.]+$/,'').slice(0,16)||'新贴纸'};
      p.items.push(item); p.cover||=item.id;
    } catch(e) { errors.push(file.name+' · '+e.message); }
  }
  save();
  if (ui.edit===p.id && ui.view==='studio') { render(); if (errors.length) displayError('work-error',errors.join('。')); }
  toast(errors.length?'部分图片未能添加，查看说明':'已添加贴纸素材');
}
function pickPersonal() {
  ui.dialog='pick-personal';
  showDialog(dialogHeader('选择自用贴纸','复制到当前作品','heart')+'<div class="dialog-body">'+(state.personal.length?'<div class="sticker-grid">'+state.personal.map(i=>btn('copy-personal',im(i)+'<span>'+esc(i.label)+'</span>',{id:i.id,class:'sticker-cell'})).join('')+'</div>':empty('heart','还没有自用贴纸','先上传一张图片制作贴纸。'))+'</div>','drawer');
}
function onAction(action, key, button) {
  const p=getPack(key), work=ui.edit&&getPack(ui.edit);
  switch (action) {
    case 'nav': nav(key); break;
    case 'category': ui.category=key; render(); break;
    case 'order': ui.order=key; render(); break;
    case 'clear-search': ui.query=''; ui.category='全部'; render(); break;
    case 'details': ui.preview=null; ui.dark=false; details(key); break;
    case 'preview': ui.preview=key; details(ui.details,true); break;
    case 'theme': ui.dark=!ui.dark; details(ui.details,true); break;
    case 'install':
      if (!p||visibility(p)!=='live'||state.installed.includes(key)) break;
      state.installed.push(key); save(); render();
      if (ui.dialog==='details'&&dialog.open) details(ui.details,true);
      toast('已添加到我的表情');
      break;
    case 'use-pack':
      nav('chat'); ui.tab=key; ui.picker=true; render(); break;
    case 'library': library(); break;
    case 'close': dialog.close(); break;
    case 'move-pack': {
      const n=state.installed.indexOf(key);
      if (n>0) [state.installed[n-1],state.installed[n]]=[state.installed[n],state.installed[n-1]];
      save(); render(); library(); break;
    }
    case 'remove-pack':
      state.installed=state.installed.filter(x=>x!==key);
      state.recent=state.recent.filter(x=>x.pack!==key);
      if (ui.tab===key) ui.tab='recent';
      save(); render(); library(); toast('已移除套装'); break;
    case 'chat': ui.chat=key; ui.picker=false; render(); break;
    case 'toggle-picker': ui.picker=!ui.picker; ui.pickerQuery=''; render(); if (ui.picker) $('.picker button')?.focus(); break;
    case 'picker-tab': ui.tab=key; ui.pickerQuery=''; render(); $('.picker .active')?.focus(); break;
    case 'emoji': {
      const input=$('#chat-text'), start=input.selectionStart, end=input.selectionEnd;
      input.setRangeText(key,start,end,'end'); ui.draft[ui.chat]=input.value; input.focus(); break;
    }
    case 'send-text': sendText(); break;
    case 'send-sticker': {
      const entry=pickerItems()[Number(key)];
      if (!entry?.item) break;
      state.recent=[entry,...state.recent.filter(r=>r.item.id!==entry.item.id||r.pack!==entry.pack)].slice(0,40);
      addMessage({kind:'sticker',...entry}); $('#chat-text')?.focus(); break;
    }
    case 'personal':
      ui.personal=null; ui.dark=false; personal(key); break;
    case 'personal-theme':
      ui.dark=!ui.dark; personal(ui.personal.key); break;
    case 'choose-file':
      document.querySelector('[data-field="'+key+'"]').click(); break;
    case 'save-personal': {
      const data=ui.personal;
      if (!data?.src||!data.label.trim()) { displayError('personal-error','请选择图片，并为贴纸命名。'); break; }
      button.disabled=true;
      imageFrom(data.src).then(img=>{
        const result={ id:data.key||id(), label:data.label.trim(), src:canvasImage(img,data.crop,data.caption) };
        const n=state.personal.findIndex(x=>x.id===result.id);
        if (n<0) state.personal.unshift(result);
        else state.personal[n]=result;
        if (ui.view==='chat') {ui.tab='personal'; ui.picker=true; ui.pickerQuery='';}
        save(); dialog.close(); render(); toast('已保存到我的贴纸');
      }).catch(e=>{button.disabled=false;displayError('personal-error',e.message);});
      break;
    }
    case 'remove-personal':
      state.personal=state.personal.filter(i=>i.id!==key);
      state.recent=state.recent.filter(x=>x.pack||x.item.id!==key);
      save(); library(); toast('已删除自用贴纸'); break;
    case 'new-work': newWork(); break;
    case 'official': newWork(true); break;
    case 'work-list': nav('studio'); break;
    case 'edit-work':
      ui.edit=key; render(); $('.workspace').scrollTo(0,0); break;
    case 'pick-personal': pickPersonal(); break;
    case 'copy-personal': {
      if (work.items.length>=24) { toast('套装最多包含 24 张贴纸'); break; }
      const source=state.personal.find(i=>i.id===key);
      if (source) {
        const item={...source,id:id()}; work.items.push(item); work.cover||=item.id;
        save(); dialog.close(); render(); toast('已复制到当前作品');
      }
      break;
    }
    case 'sample':
      p.items=celebration.map(([a,b])=>sticker(a,b)); p.cover=p.items[0].id;
      p.title||='下班时间到'; p.description||='结束忙碌的一天，用这些表情和朋友打个招呼。';
      p.license='Microsoft Fluent Emoji · MIT · https://github.com/microsoft/fluentui-emoji';
      if (p.managed) p.source='开源精选';
      save(); render(); toast('已载入 8 张演示素材'); break;
    case 'cover': work.cover=key; save(); render(); break;
    case 'remove-item':
      work.items=work.items.filter(i=>i.id!==key); if(work.cover===key) work.cover=work.items[0]?.id;
      save(); render(); break;
    case 'move-item': {
      const n=work.items.findIndex(i=>i.id===key);
      if (n>0) [work.items[n-1],work.items[n]]=[work.items[n],work.items[n-1]];
      save(); render(); break;
    }
    case 'work-preview': previewWork(key); break;
    case 'submit': {
      const problem=p.title.trim().length<2?'请填写至少 2 字的套装名称。':!p.description.trim()?'请填写作品介绍。':!p.author.trim()?'请填写作者署名。':p.items.length<8?'请添加至少 8 张贴纸。':p.items.some(i=>!i.label.trim())?'请填写每张贴纸的名称。':!p.rights?'请确认公开传播权利。':p.source==='开源精选'&&!p.license?.trim()?'请填写开源素材来源与许可。':'';
      if (problem) { displayError('work-error',problem); toast(problem); $('#work-error').scrollIntoView({block:'nearest'}); break; }
      if (p.status==='changes') p.version++;
      p.status='pending'; p.note=''; p.date=now(); ui.admin='pending';
      state.log.unshift({action:'提交审核',title:p.title,note:'v'+p.version,date:p.date});
      save(); render(); toast('已提交审核'); break;
    }
    case 'withdraw':
      p.status='draft'; p.date=now(); save(); render(); toast('已撤回至草稿'); break;
    case 'new-version':
      p.liveItems||=structuredClone(p.items);
      p.liveSnapshot||=Object.fromEntries(['title','description','author','category','source','cover','license'].map(k=>[k,p[k]]));
      p.releasedVersion||=p.version;
      p.serving=p.status; p.status='draft'; p.version++; p.note=''; p.date=now();
      save(); render(); toast('已创建修订草稿'); break;
    case 'admin-tab': ui.admin=key; ui.adminQuery=''; render(); break;
    case 'admin-search':
      ui.adminQuery=$('#admin-search input').value; render(); break;
    case 'review': ui.dark=false; review(key); break;
    case 'review-theme': {
      const reason=$('#review-note').value;
      ui.dark=!ui.dark; review(key); $('#review-note').value=reason; break;
    }
    case 'transition': transition(key); break;
    case 'feature':
      p.featured=!p.featured;
      if (p.featured) state.packs.filter(x=>x.id!==key).forEach(x=>x.featured=false);
      state.log.unshift({action:p.featured?'设为推荐':'取消推荐',title:p.title,note:'',date:now()});
      save(); review(key); toast(p.featured?'已设为商城推荐':'已取消商城推荐'); break;
    case 'report': report(key); break;
    case 'submit-report':
      state.reports.unshift({ id:id(), pack:key, reason:$('#report-reason').value, detail:$('#report-detail').value.trim(), date:now(), closed:false });
      save(); dialog.close(); toast('举报已提交'); break;
    case 'resolve-report': {
      const record=state.reports.find(x=>x.id===key); record.closed=true;
      state.log.unshift({action:'处理举报',title:getPack(record.pack)?.title||'表情套装',note:record.reason,date:now()});
      save(); render(); toast('已处理举报'); break;
    }
    case 'notices': notices(); break;
  }
}
document.addEventListener('click',e=>{
  const b=e.target.closest('button[data-action]');
  if (b) onAction(b.dataset.action,b.dataset.id,b);
});
document.addEventListener('input',e=>{
  const el=e.target;
  if(el.id==='market-search') { ui.query=el.value; $('#market-results').innerHTML=marketResults(); }
  else if(el.id==='picker-search') { ui.pickerQuery=el.value; $('#picker-cells').innerHTML=pickerCells(); }
  else if(el.id==='chat-text') ui.draft[ui.chat]=el.value;
  else if(el.dataset.field && el.type!=='file') captureField(el);
});
document.addEventListener('change',async e=>{
  const el=e.target, field=el.dataset.field;
  if (field==='personal-file'&&el.files.length) {
    const context=ui.personal;
    try {
      const src=await processImage(el.files[0],false);
      if(ui.personal===context&&dialog.open&&ui.dialog==='personal') {
        context.src=src; personal(context.key);
      }
    } catch(error) { displayError('personal-error',error.message); }
  } else if (field==='work-file') await addFiles(el.files);
});
document.addEventListener('submit',e=>{
  if (e.target.id==='admin-search') { e.preventDefault(); onAction('admin-search'); }
});
document.addEventListener('keydown',e=>{
  if (e.target.id==='chat-text'&&e.key==='Enter'&&!e.shiftKey&&!e.isComposing&&e.keyCode!==229) {
    e.preventDefault(); sendText();
  }
  if(e.key==='Escape'&&ui.picker&&!dialog.open) { ui.picker=false;render(); $('[data-action="toggle-picker"]')?.focus(); }
});
document.addEventListener('dragstart',e=>{
  const tile=e.target.closest('.asset-img[draggable]');
  if (tile) e.dataTransfer.setData('application/x-wujie-sticker',tile.closest('[data-sort-item]').dataset.sortItem);
});
document.addEventListener('dragover',e=>{
  if (e.target.closest('[data-sort-item]')&&e.dataTransfer.types.includes('application/x-wujie-sticker')) e.preventDefault();
  const drop=e.target.closest('[data-drop]');
  if (drop) { e.preventDefault(); drop.classList.add('over'); }
});
document.addEventListener('dragleave',e=>e.target.closest('[data-drop]')?.classList.remove('over'));
document.addEventListener('drop',e=>{
  const tile=e.target.closest('[data-sort-item]');
  const source=e.dataTransfer.getData('application/x-wujie-sticker');
  if (tile&&source) {
    e.preventDefault();
    const p=getPack(ui.edit);
    const from=p.items.findIndex(i=>i.id===source), to=p.items.findIndex(i=>i.id===tile.dataset.sortItem);
    if (from>=0&&to>=0&&from!==to) {
      p.items.splice(to,0,p.items.splice(from,1)[0]); save(); render();
    }
    return;
  }
  const drop=e.target.closest('[data-drop]');
  if (drop) { e.preventDefault(); drop.classList.remove('over'); addFiles(e.dataTransfer.files); }
});
loadDB().then(render);

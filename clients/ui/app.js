const $ = id => document.getElementById(id)
const all = query => document.querySelectorAll(query)
const paths = {
  compass: 'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M16 8l-2.5 5.5L8 16l2.5-5.5Z',
  heart: 'M12 21S2 14.3 2 8a5.5 5.5 0 0 1 10-3 5.5 5.5 0 0 1 10 3c0 6.3-10 13-10 13Z',
  recent: 'M3 12a9 9 0 1 0 2-6L3 8m0-5v5h5m4-1v5l3 2',
  radio: 'M4 7l15-5M4 7h16q2 0 2 2v10q0 2-2 2H4q-2 0-2-2V9q0-2 2-2M5 11h14M5 16h4m10 0a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
  plus: 'M12 4v16M4 12h16', close: 'M5 5l14 14M19 5 5 19',
  settings: 'M3 7h4m4 0h10M3 17h10m4 0h4M11 7a2 2 0 1 1-4 0 2 2 0 0 1 4 0m6 10a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
  expand: 'M5 10V5h5m4 0h5v5M5 14v5h5m4 0h5v-5',
  search: 'M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0m-2 5 6 6',
  prev: 'M18 5 7 12l11 7ZM5 5h1v14H5Z', next: 'M6 5l11 7-11 7ZM18 5h1v14h-1Z',
  play: 'M7 4l13 8-13 8Z', stop: 'M6 6h12v12H6Z',
  shuffle: 'M3 6h3c5 0 6 12 12 12h3l-3-3m3 3-3 3M3 18h3c1 0 2-1 3-2m5-8c1-1 2-2 4-2h3l-3-3m3 3-3 3',
  streams: 'M3 7.5h17.5M17 4l3.5 3.5L17 11M21 16.5H3.5M7 13l-3.5 3.5L7 20',
  moon: 'M20.5 14.1A9 9 0 0 1 9.9 3.5 9 9 0 1 0 20.5 14.1Z',
  volume: 'M3 9h4l5-4v14l-5-4H3Zm13 0q3 3 0 6m3-9q6 6 0 12',
  muted: 'M3 9h4l5-4v14l-5-4H3Zm13 1 5 5m0-5-5 5',
  more: 'M5 12v.2M12 12v.2M19 12v.2'
}
function icon(el, name, title) {
  el.querySelector('svg')?.remove()
  const svg = document.createElementNS('http://www.w3.org/2000/svg','svg')
  svg.setAttribute('class','icon')
  svg.setAttribute('viewBox','0 0 24 24')
  svg.setAttribute('aria-hidden','true')
  const path = document.createElementNS(svg.namespaceURI,'path')
  path.setAttribute('d',paths[name])
  if (name === 'more') path.setAttribute('stroke-width', 3.6)
  svg.append(path)
  el.prepend(svg)
  if (title) el.title = title
  if (el.title) el.setAttribute('aria-label',el.title)
}
all('[data-icon]').forEach(el => icon(el,el.dataset.icon))
for(let i=0; i<77; i++) {
  const tick = document.createElementNS('http://www.w3.org/2000/svg','path')
  tick.setAttribute('d','M' + (40 + i*6) + ' 122v-' + (i%5 ? 9 : 20))
  tick.setAttribute('stroke','#ffebc585')
  $('ticks').append(tick)
}
if (location.search === '?popup') {
  document.body.classList.add('popup')
  $('expand').hidden = false
  $('expand').onclick = () => chrome.tabs.create({url:'index.html'})
}
const list = $('list')
let catalog, view = 'discover', genre = '全部', results = [], rendered = 0
let state = {status:'idle', line:0, station:read('last', null)}
let recentQueue = [], volume = read('volume', 0.7)
const currentEntry = s => catalog?.lookup.get(stationId(s)) || s
const currentId = s => stationId(currentEntry(s))
const favoriteKeys = () => new Set(read('favorites',[]).map(currentId))
let favoriteIds = favoriteKeys()
const playing = () => ['loading','live'].includes(state.status)
const same = (a,b) => a && b && currentId(a) === currentId(b)
const favorite = s => favoriteIds.has(currentId(s))
function streamIndex(station,url) {
  return url ? Math.max(0,station.sources.findIndex(route => route[0] === url)) : 0
}
function preferredStream(station) {
  if (station.sources.length === 1) return 0
  const recent = read('recent',[]).find(item => same(item,station))
  return streamIndex(station,recent?.sources[recent.lastLine]?.[0])
}
if (state.station) state.line = preferredStream(state.station)

let hideNotice
function notice(text) {
  const toast = $('toast')
  ;($('panel').open ? $('panel') : document.body).append(toast)
  toast.textContent = text
  toast.hidden = false
  clearTimeout(hideNotice)
  hideNotice = setTimeout(() => toast.hidden = true, 2600)
}
function store(key, value) {
  try {
    localStorage.setItem(key,key === pref ? value : JSON.stringify(value))
    return true
  } catch {
    notice(tr('无法保存到本机，请检查可用空间。'))
    return false
  }
}
function updateTimer() {
  $('sleep').lastElementChild.textContent = state.until > Date.now() ? tr('{n}分', Math.ceil((state.until-Date.now())/60000)) : ''
}
setInterval(updateTimer,10000)
let shownFailure
function updateFailure() {
  const dialog = $('failure')
  if (state.status !== 'failed') {
    if (dialog.open) dialog.close()
    return
  }
  const count = state.station.sources.length
  $('failedStation').textContent = state.station.name
  $('failureReason').textContent = count > 1
    ? tr('已尝试全部 {n} 条线路，仍无法连接。\n请检查网络或稍后重试。',count)
    : tr('重试后仍无法连接这个电台。\n请检查网络或稍后重试。')
  $('chooseStream').hidden = count === 1
  // The popup, the full player and a state refresh can observe the same failure.
  if (document.hidden || (!desktop && !document.hasFocus()) ||
      $('panel').open || dialog.open || !state.failureId ||
      shownFailure === state.failureId || localStorage.getItem('shownFailure') === String(state.failureId)) return
  dialog.showModal()
  shownFailure = state.failureId
  try { localStorage.setItem('shownFailure',String(shownFailure)) } catch { /* Storage may be full. */ }
}
$('panel').addEventListener('close',updateFailure)
// A visible extension in another browser window must not claim the foreground alert.
if (!desktop) window.addEventListener('focus',updateFailure)
$('dismissFailure').onclick = () => $('failure').close()
$('retryStream').onclick = () => {
  $('failure').close()
  play(state.station,0)
}
$('chooseStream').onclick = () => {
  $('failure').close()
  lines(state.station)
}
function reflect(s) {
  if (!s?.station) return
  const old = state
  state = s
  const current = s.station
  if (s.status === 'live' && (old.status !== 'live' || !same(old.station,current) || old.line !== s.line)) {
    const latest = compact(currentEntry(current))
    latest.lastLine = streamIndex(latest,current.sources[s.line][0])
    store('recent',[latest,...read('recent',[]).filter(i => !same(i,latest))].slice(0,100))
    if (view === 'recent') appendRecent(latest)
  }
  $('title').textContent = $('title').title = current.name
  $('subtitle').textContent = label(current) + '  ·  ' + tr(current.sources[s.line][1])
  const connecting = s.switching ? tr(current.sources.length > 1 ? '正在换源' : '正在重连') : tr('正在连接')
  $('status').textContent = {idle:tr('准备收听'), loading:connecting, live:tr('正在直播'),failed:tr('连接失败，点击播放重试')}[s.status]
  $('deck').classList.toggle('live',s.status === 'live')
  const line = $('line')
  line.hidden = false
  const count = current.sources.length
  $('streamPosition').textContent = count > 1 && !s.replacement && s.status !== 'failed'
    ? (s.line+1)+'/'+count : ''
  const caption = s.replacement ? tr('选择播放源') :
    tr(count > 1 ? '切换源' : '播放源') + ' ' + (s.line+1) + '/' + count
  line.title = caption
  line.setAttribute('aria-label',caption)
  // Keep the check mark in sync if the player changes streams with the picker open.
  if ($('panel').open && !$('options').hidden && $('options').station) markStream()
  icon($('play'),playing() ? 'stop':'play',playing() ? tr('停止'):tr('播放'))
  $('star').classList.toggle('filled',favorite(current))
  $('star').setAttribute('aria-pressed',String(favorite(current)))
  for (const row of list.children) row.classList.toggle('active',playing() && same(row.station,current))
  updateTimer()
  updateFailure()
}
let requestId = 0
async function dispatch(type, extra={}) {
  const id = type === 'volume' ? null : ++requestId
  try {
    const command = {type,...extra}
    const result = desktop ? window.radioCommand(command) : await chrome.runtime.sendMessage({to:'radio',command})
    if (result?.error) throw Error(result.error)
    if (id !== requestId) return
    if (type === 'state' && !result?.station) {
      if (state.status !== 'failed') reflect({...state, status:'idle',until:0})
    } else reflect(result)
    if (type === 'state' && result?.station) syncStation()
  } catch (e) { console.warn(e); notice(tr('播放器连接失败，请重新打开世界之声')) }
}
if (desktop) window.addEventListener('tuned',e => reflect(e.detail))
else chrome.runtime.onMessage.addListener(msg => { if (msg.to === 'ui') reflect(msg.state) })
reflect(state)
dispatch('state')
let pendingSelection
async function play(item, line) {
  if (!item) return
  if (line === undefined && state.status === 'live' && !pendingSelection && same(item,state.station)) return
  if (state.status === 'failed') shownFailure = state.failureId
  const station = compact(item)
  line ??= preferredStream(station)
  store('last',station)
  pendingSelection = station
  try {
    await dispatch('play',{station,line,volume,revision:catalog?.manifest.revision})
  } finally {
    if (pendingSelection === station) pendingSelection = null
  }
}
$('play').onclick = () => {
  if (playing() || pendingSelection) {
    pendingSelection = null
    return dispatch('stop')
  }
  return play(state.station,state.status === 'failed' ? 0 : state.line)
}
function step(by) {
  if (!results.length) return notice(tr('列表中暂无电台'))
  const current = pendingSelection || state.station
  const key = current && currentId(current)
  const i = results.findIndex(item => stationId(item) === key)
  const next = i < 0 ? (by > 0 ? 0 : results.length-1) : (i + by + results.length)%results.length
  play(results[next])
  if (next === rendered) draw()
  list.children[next]?.scrollIntoView({block:'nearest'})
}
$('prev').onclick = () => step(-1)
$('next').onclick = () => step(1)
$('shuffle').onclick = () => {
  if (!results.length) return notice(tr('列表中暂无电台'))
  let i = Math.floor(Math.random()*results.length)
  if (results.length > 1 && same(results[i],pendingSelection || state.station)) {
    i = (i+1+Math.floor(Math.random()*(results.length-1))) % results.length
  }
  play(results[i])
}
function displayVolume() {
  $('volume').value = volume*100
  icon($('mute'),volume ? 'volume':'muted',volume ? tr('静音'):tr('取消静音'))
}
function setVolume(value) {
  volume = value
  store('volume', volume)
  displayVolume()
  dispatch('volume',{volume})
}
displayVolume()
$('volume').oninput = e => setVolume(+e.target.value/100)
$('mute').onclick = () => {
  if (volume) store('priorVolume',volume)
  setVolume(volume ? 0 : read('priorVolume',0.7))
}
function toggle(s) {
  if (!s) return
  const favorites = read('favorites',[])
  const next = favorites.filter(i => !same(i,s))
  if (next.length === favorites.length) next.unshift(compact(currentEntry(s)))
  if (!store('favorites',next)) return
  favoriteIds = new Set(next.map(currentId))
  reflect(state)
  if (view === 'favorites') filter()
  for(const row of list.children) if (row.station) row.querySelector('.fav').classList.toggle('filled',favorite(row.station))
}
$('star').onclick = () => toggle(state.station)

function node(tag, cls, text) {
  const el = document.createElement(tag)
  el.className = cls
  if (text !== undefined) el.textContent = text
  return el
}
function draw() {
  const end = Math.min(rendered+45,results.length)
  const colors = ['#c86035','#21685e','#ad592f','#3e5671','#955061','#4d7559','#766096','#986721']
  for (;rendered<end; rendered++) {
    const s = compact(results[rendered])
    const row = node('div','row')
    row.station = s
    if (playing() && same(s,state.station)) row.classList.add('active')
    const button = node('button','station')
    button.title = s.name
    const code = s.name.match(/^[a-zA-Z]{2,3}/)?.[0].toUpperCase() || Array.from(s.name).slice(0,2).join('')
    const art = node('span','art',code)
    const hash = Array.from(s.name).reduce((val,c) => (val*31 + c.codePointAt(0))|0,0)
    art.style.setProperty('--art',colors[Math.abs(hash)%colors.length])
    const info = node('span','info')
    info.append(node('b','',s.name),node('small','',label(s)))
    button.append(art,info)
    if (s.sources.length>1) button.append(node('span','tag',tr('{n} 条线路',s.sources.length)))
    button.onclick = () => play(s)
    const fav = node('button',favorite(s) ? 'fav filled' : 'fav')
    icon(fav,'heart',tr('切换收藏'))
    fav.onclick = () => toggle(s)
    const more = node('button','')
    icon(more,'more',tr('选择线路或管理电台'))
    more.onclick = () => lines(s,true)
    row.append(button,fav,more)
    list.append(row)
  }
}
list.onscroll = () => { if (list.scrollHeight-list.scrollTop-list.clientHeight < 480) draw() }
// Keep the visible order until the user reopens History. Playback still updates recency on disk.
function appendRecent(item) {
  if (item && !recentQueue.some(s => same(s,item))) {
    if (recentQueue.length >= 100) recentQueue.pop()
    recentQueue.push(item)
    filter()
  }
}
function filter() {
  const region = $('region').value
  $('area').hidden = region !== 'CN'
  const area = region === 'CN' ? $('area').value : ''
  $('region').classList.toggle('full-region',fixedRegions.has(region))
  $('area').classList.toggle('full-region',fixedAreas.has(area))
  const terms = $('search').value.trim().toLowerCase().split(/\s+/).filter(Boolean)
  const base = view === 'discover' ? catalog?.stations || [] : view === 'recent' ? recentQueue : read(view,[])
  results = base.filter(s => (!region || region === s.code) && (!area || area === s.area) &&
    (genre === '全部' || genre === s.genre) && terms.every(t => (s.keywords || searchLabels(s)).includes(t)))
  $('count').textContent = tr('{n} 个电台',results.length)
  list.replaceChildren()
  rendered = 0
  list.scrollTop = 0
  draw()
  if (!results.length) list.append(node('div','empty',terms.length || region || genre !== '全部' ? tr('没有找到电台，换个关键词或筛选条件试试') :
    {discover:tr('正在加载目录…'),favorites:tr('点电台旁的爱心，即可添加收藏'),recent:tr('收听过的电台会显示在这里'),custom:tr('点击「＋」添加自己的电台')}[view]))
}
function chooseGenre(button) {
  genre = button.dataset.genre
  all('#genres button').forEach(b => b.classList.toggle('selected', b===button))
  button.scrollIntoView({block:'nearest',inline:'nearest'})
  filter()
}
for (const type of ['全部','音乐','新闻','交通','谈话','爵士','古典','体育','综合']) {
  const b = node('button', type === genre ? 'selected':'',tr(type))
  b.dataset.genre = type
  b.onclick = () => chooseGenre(b)
  $('genres').append(b)
}
function updateGenreScroll() {
  const strip = $('genres')
  strip.classList.toggle('cut',strip.scrollLeft+strip.clientWidth < strip.scrollWidth-1)
}
$('genres').onscroll = updateGenreScroll
new ResizeObserver(updateGenreScroll).observe($('genres'))
$('genres').onwheel = e => { $('genres').scrollLeft += e.deltaY }
function selectView(next) {
  view = next
  if (view === 'recent') recentQueue = read('recent',[])
  all('[data-view]').forEach(b => {
    b.classList.toggle('selected',b.dataset.view===view)
    if (b.dataset.view === view) $('heading').textContent = b.textContent
  })
  $('search').value = $('region').value = $('area').value = ''
  chooseGenre($('genres').firstElementChild)
}
all('[data-view]').forEach(b => b.onclick = () => selectView(b.dataset.view))
$('region').onchange = $('area').onchange = filter
let debounce
$('search').oninput = () => { clearTimeout(debounce); debounce = setTimeout(filter,120) }
document.addEventListener('keydown',e => {
  if (e.defaultPrevented || e.isComposing || $('panel').open || $('failure').open) return
  if (e.ctrlKey && e.key === 'k') {
    e.preventDefault()
    $('search').focus()
    $('search').select()
    return
  }
  if (e.altKey || e.ctrlKey || e.metaKey || e.shiftKey ||
      e.target.closest('input,select,textarea,[contenteditable]')) return
  if (e.key === ' ' && e.target.closest('button')) return
  const target = {ArrowLeft:'prev',ArrowRight:'next',' ':'play',m:'mute',M:'mute'}[e.key]
  if (!target || e.repeat) return
  e.preventDefault()
  $(target).click()
})

function panel(title, id) {
  $('panel').querySelector('h3').textContent = title
  for (const key of ['preferences','customForm','options']) $(key).hidden = id !== key
  $('panel').showModal()
  $('panel').scrollTop = 0
}
$('close').onclick = () => $('panel').close()
function choices(title, options) {
  $('options').station = null
  $('options').replaceChildren()
  for (const [text, callback, selected] of options) {
    const b = node('button',selected ? 'selected':'',text)
    b.onclick = () => { $('panel').close(); callback() }
    $('options').append(b)
  }
  panel(title,'options')
}
function markStream() {
  const station = $('options').station
  const selected = same(station,state.station) && state.station.sources[state.line]?.[0]
  const buttons = $('options').querySelectorAll('button')
  station.sources.forEach(([url],i) => {
    buttons[i].classList.toggle('selected',url === selected)
    buttons[i].setAttribute('aria-pressed',String(url === selected))
  })
}
function lines(s, manage = false) {
  if (!s) return
  const options = s.sources.map(([url,format,kbps],i) => [
    (i+1)+' · '+tr(format)+(kbps ? ' '+kbps+' kbps':'')+' · '+new URL(url).hostname,
    () => play(s,i)])
  if (manage && view === 'custom' && !s.code) options.push([tr('从自建电台中移除'), () => {
    store('custom',read('custom',[]).filter(item => !same(item,s)))
    filter()
  }])
  choices(tr('选择播放源'),options)
  $('options').station = s
  $('options').prepend(node('p','stream-hint',tr(s.sources.length > 1
    ? '连续 5 秒没有播放进度时，自动切换到下一条线路。'
    : '这个电台只有一个播放源。点选可重新连接。')))
  markStream()
}
$('line').onclick = () => lines(state.replacement || state.station)
$('sleep').onclick = () => {
  if (!playing()) return notice(tr('请先播放电台'))
  choices(tr('睡眠定时'),[15,30,45,60,90,120,0].map(minutes => [minutes ? tr('{n} 分钟后停止',minutes) : tr('取消定时'),
    () => dispatch('sleep',{minutes})]))
}
$('add').onclick = () => panel(tr('添加电台'),'customForm')
function custom(name, url) {
  const u = new URL(url)
  if (!/^https?:$/.test(u.protocol) || u.username || u.password || !name.trim() || url.length>4096)
    throw Error(tr('仅支持 HTTP 和 HTTPS 直播地址'))
  return {name:name.trim().slice(0,100),code:'',area:'',genre:'',sources:[[u.href,/\.m3u8$/i.test(u.pathname) ? 'HLS':'音频',0]]}
}
function insert(entries) {
  const merged = new Map(read('custom',[]).map(s => [stationId(s),s]))
  for (const s of entries) merged.set(stationId(s),s)
  if (!store('custom',[...merged.values()])) return
  $('panel').close()
  $('customForm').reset()
  selectView('custom')
}
$('customForm').onsubmit = e => {
  e.preventDefault()
  try {insert([custom($('customName').value, $('url').value)])}
  catch {notice(tr('请检查名称和 HTTP(S) 直播地址'))}
}
$('choose').onclick = () => $('file').click()
$('file').onchange = async e => {
  const file = e.target.files[0]
  e.target.value = ''
  if (!file) return
  if (file.size > 1048576) return notice(tr('文件超过 1 MB'))
  let content
  try { content = await file.text() }
  catch { return notice(tr('无法读取文件，请重新选择')) }
  if (/^\s*#EXT-X-/im.test(content)) return notice(tr('HLS 直播请直接填写网址'))
  let name = ''
  const entries = new Map()
  for(const line of content.split(/\r?\n/).map(l => l.trim())) {
    if (/^#EXTINF:/i.test(line)) {
      name = line.includes(',') ? line.slice(line.indexOf(',')+1).trim() : ''
    } else if (line && !line.startsWith('#')) {
      try {
        if (/^https?:\/\//i.test(line)) {
          const station = custom(name || new URL(line).hostname,line)
          entries.set(stationId(station),station)
        }
      } catch {}
      name = ''
      if (entries.size>1000) return notice(tr('每次最多导入 1,000 个电台'))
    }
  }
  if (!entries.size) return notice(tr('没有找到可用地址'))
  insert(entries.values())
}
function syncStation() {
  const previous = state.replacement || state.station
  if (!catalog || !previous?.code || (state.revision || 0) >= catalog.manifest.revision) return
  const station = compact(currentEntry(previous))
  const revision = catalog.manifest.revision
  const hasPlayer = state.revision !== undefined || playing()
  // Reconcile a saved selection even when there is no background player.
  if (!playing()) {
    const url = state.station.sources[state.line][0]
    const line = Math.max(0,station.sources.findIndex(route => route[0] === url))
    reflect({...state,station,line,revision,replacement:null})
  }
  if (hasPlayer) {
    dispatch('catalog',{code:previous.code,name:previous.name,station,revision})
  }
}
function install(data) {
  catalog = data
  const {stations} = data
  const refresh = item => {
    const latest = compact(currentEntry(item))
    if (Number.isInteger(item.lastLine))
      latest.lastLine = streamIndex(latest,item.sources[item.lastLine]?.[0])
    return latest
  }
  const refreshList = items => {
    const seen = new Set()
    return items.map(refresh).filter(item => {
      const key = stationId(item)
      if (seen.has(key)) return false
      seen.add(key)
      return true
    })
  }
  for (const key of ['favorites','recent']) {
    const items = read(key,[])
    if (items.length) store(key,refreshList(items))
  }
  if (view === 'recent') recentQueue = refreshList(recentQueue)
  favoriteIds = favoriteKeys()
  if (!state.station) reflect({...state,station:compact(stations[0])})
  else syncStation()
  if (!activeRoute) busy(false)
  renderFilters()
}
function renderFilters() {
  const {stations, names} = catalog
  const region = $('region'), area = $('area')
  const before = [region.value,area.value]
  region.replaceChildren(new Option(tr('全球'),''))
  const sort = (a,b) => a.localeCompare(b,locale)
  for(const [code,name] of [...names.keys()].map(code => [code,country(code)]).sort(([a,x],[b,y]) => a==='CN' ? -1 : b==='CN' ? 1 : sort(x,y)))
    region.add(new Option(name,code))
  area.replaceChildren(new Option(tr('全部地区'),''))
  const provinces = stations.filter(s => s.code === 'CN').map(s => s.area).filter(Boolean)
  for(const name of [...new Set(provinces)].sort((a,b) => sort(areaName(a),areaName(b)))) area.add(new Option(areaName(name),name))
  region.value = before[0]
  area.value = before[1]
  $('summary').textContent = tr('当前目录共 {n} 个电台',stations.length)
  filter()
}
function routeMode() {
  const mode = read('route','auto')
  return ['github','cdn'].includes(mode) ? mode : 'auto'
}
const sourceLabel = route => ({github:'GitHub',cdn:'jsDelivr',offline:tr('离线包')})[route] || ''
let activeRoute = ''
function checked() {
  if (activeRoute) {
    $('checked').textContent = activeRoute === 'offline' ? tr('正在校验离线包…') :
      sourceLabel(activeRoute) + ' · ' + tr('正在检查…')
    return
  }
  const time = read('checked',0)
  const source = sourceLabel(read('lastRoute',''))
  $('checked').textContent = time ? [source,tr('上次检查于 {n}',new Date(time).toLocaleString(locale))].filter(Boolean).join(' · ') : tr('尚未检查更新')
}
function busy(value) {
  for (const id of ['update','route','offline']) $(id).disabled = value
}
async function check(manual, file) {
  if (!catalog || activeRoute) return
  const elapsed = Date.now()-read('attempt',0)
  if (!manual && (!read('auto',true) || (elapsed >= 0 && elapsed < 86400000))) return
  busy(true)
  const report = route => { activeRoute = route; checked() }
  try {
    if (file) report('offline')
    const result = file ? await importCatalog(file,catalog.manifest) :
      await updateCatalog(catalog.manifest,routeMode(),report)
    if (result) install(result)
    store('lastRoute',activeRoute)
    store('checked',Date.now())
    activeRoute = ''
    checked()
    $('checked').textContent = (result ? tr('已更新。'):tr('已是最新。')) + $('checked').textContent
  } catch (e) {
    console.warn(e)
    $('checked').textContent = file ? tr('离线包无效或版本过旧。已保留原目录。') : tr('更新失败，继续使用本机目录。')
  } finally {
    activeRoute = ''
    busy(false)
    if (!file) store('attempt',Date.now())
  }
}
$('route').value = routeMode()
$('route').onchange = e => {
  if (!store('route',e.target.value)) e.target.value = routeMode()
}
$('offline').onclick = () => $('offlineFile').click()
$('offlineFile').onchange = e => {
  const file = e.target.files[0]
  e.target.value = ''
  if (file) check(true,file)
}
$('settings').onclick = () => panel(tr('设置与更新'),'preferences')
$('update').onclick = () => check(true)
$('auto').checked = read('auto',true)
$('auto').onchange = e => {
  if (!store('auto',e.target.checked)) e.target.checked = read('auto',true)
}
checked()
document.addEventListener('visibilitychange',() => {
  if (!document.hidden) { dispatch('state'); check(false) }
})
window.addEventListener('storage', e => {
  if (e.key === 'route') $('route').value = routeMode()
  if (e.key === 'auto') $('auto').checked = read('auto',true)
  if (e.key === 'favorites') { favoriteIds = favoriteKeys(); reflect(state); filter() }
  if (e.key === 'volume') { volume = read('volume',0.7); displayVolume() }
  if (view === 'recent' && e.key === 'recent') appendRecent(read('recent',[])[0])
  if (view === 'custom' && e.key === 'custom') filter()
})
loadCatalog().then(data => { install(data); check(false) }).catch(e => {
  console.error(e)
  $('count').textContent = tr('目录加载失败')
  list.textContent = tr('请完整解压安装包后重试。')
})

function changeLanguage() {
  localize()
  document.querySelectorAll('[data-genre]').forEach(el => { el.textContent = tr(el.dataset.genre) })
  updateGenreScroll()
  $('heading').textContent = document.querySelector('nav .selected').textContent
  if ($('panel').open && !$('preferences').hidden) $('panel').querySelector('h3').textContent = tr('设置与更新')
  if (catalog) renderFilters()
  checked()
  reflect(state)
  displayVolume()
}
$('language').onchange = e => {
  store(pref,e.target.value)
  changeLanguage()
}
window.addEventListener('storage',e => { if (e.key === pref) changeLanguage() })
window.addEventListener('languagechange',() => { if ($('language').value === 'system') changeLanguage() })

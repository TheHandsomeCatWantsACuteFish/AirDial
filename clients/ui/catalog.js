const releases = 'https://github.com/TheHandsomeCatWantsACuteFish/AirDial/releases/download/catalog-v1/'
const bundled = '99aabaf8a32c0660193580c35f89f8dd330a263cec5ad24a3a1bfc9f44e6c830'
const desktop = !!window.chrome?.webview
const regionNames = Object.fromEntries(['en','zh-CN'].map(lang => [lang, new Intl.DisplayNames(lang,{type:'region'})]))
// Region codes and CN subdivisions share labels but keep their original filter keys.
const fixedRegions = new Map([
  ['HK', {area:'香港', 'zh-CN':'中国香港', en:'Hong Kong, China'}],
  ['MO', {area:'澳门', 'zh-CN':'中国澳门', en:'Macao, China', alias:'Macau'}],
  ['TW', {area:'台湾', 'zh-CN':'中国台湾', en:'Taiwan, China'}]
])
const fixedAreas = new Map()
for (const entry of fixedRegions.values()) {
  fixedAreas.set(entry.area,entry)
  fixedAreas.set(entry['zh-CN'],entry)
}
const fixedRegion = s => s.code === 'CN' ? fixedAreas.get(s.area) : fixedRegions.get(s.code)
const country = code => fixedRegions.get(code)?.[locale] ??
  (code === 'ZZ' ? tr('其他地区') : code ? regionNames[locale].of(code) : tr('自建'))
const areaName = area => fixedAreas.get(area)?.[locale] ?? tr(area)
function searchLabels(s) {
  const fixed = fixedRegion(s)
  return [s.name, s.genre, s.area, english[s.genre], english[s.area],
    ...(fixed ? [fixed.en, fixed['zh-CN'], fixed.alias] : []),
    ...(s.code ? [s.code,regionNames.en.of(s.code),regionNames['zh-CN'].of(s.code)] : [])].join(' ').toLowerCase()
}
const store = (key, value) => localStorage.setItem(key, JSON.stringify(value))
const read = (key, fallback) => JSON.parse(localStorage.getItem(key) || 'null') ?? fallback
function label(s) {
  const fixed = fixedRegion(s)
  const place = fixed ? [fixed[locale]] : [country(s.code), s.code === 'CN' ? areaName(s.area) : '']
  return [...place, tr(s.genre)].filter(Boolean).join(' · ')
}
const stationId = s => s.code ? s.code + ':' + s.name : s.sources[0][0]
function compact({name, code, area, genre, sources}) {
  return {name, code, area, genre, sources: typeof sources === 'string' ? JSON.parse(sources) : sources}
}
const sql = initSqlJs()
const database = new Promise((resolve, reject) => {
  const op = indexedDB.open('airdial', 1)
  op.onupgradeneeded = () => op.result.createObjectStore('catalog')
  op.onerror = () => reject(op.error)
  op.onsuccess = () => resolve(op.result)
})

async function cache(value) {
  const db = await database
  return new Promise((resolve, reject) => {
    const tx = db.transaction('catalog', value ? 'readwrite' : 'readonly')
    const data = tx.objectStore('catalog')
    const op = value ? data.put(value, 'latest') : data.get('latest')
    tx.oncomplete = () => resolve(op.result)
    tx.onabort = () => reject(tx.error)
  })
}

async function limited(stream, limit) {
  const reader = stream.getReader()
  let size = 0
  const parts = []
  while (true) {
    const {done, value} = await reader.read()
    if (done) return new Uint8Array(await new Blob(parts).arrayBuffer())
    if ((size += value.length) > limit) { await reader.cancel(); throw Error(tr('文件过大')) }
    parts.push(value)
  }
}
async function unpack(bytes, manifest) {
  if (sha256(bytes) !== manifest.sha256 || (manifest.bytes && manifest.bytes !== bytes.length))
    throw Error(tr('目录校验失败'))
  const decompressed = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'))
  const db = new (await sql).Database(await limited(decompressed, 96 * 1024 * 1024))
  const stations = [], lookup = new Map(), names = new Map()
  try {
    if (db.exec('PRAGMA user_version')[0].values[0][0] !== 3) throw Error(tr('不支持此目录版本'))
    const stmt = db.prepare('SELECT name, code, area, genre, keywords, sources FROM stations ORDER BY rowid')
    while (stmt.step()) {
      const [name, code, area, genre, keywords, sources] = stmt.get()
      if (!names.has(code)) names.set(code, country(code))
      const item = {name, code, area, genre, keywords: searchLabels({name,genre,area,code}) + ' ' + keywords, sources}
      stations.push(item)
      lookup.set(stationId(item), item)
    }
    stmt.free()
    if (!stations.length || (manifest.stations && stations.length !== manifest.stations))
      throw Error(tr('电台数量不符'))
    for (const [a,b,c,d] of db.exec("SELECT 'CN',old_name,'CN',current_name FROM cn_renames UNION ALL SELECT old_code,old_name,current_code,current_name FROM world_renames")[0]?.values || []) {
      const dest = lookup.get(c + ':' + d)
      if (dest && !lookup.has(a + ':' + b)) lookup.set(a + ':' + b, dest)
    }
  } finally { db.close() }
  return {stations, lookup, names, manifest}
}
async function loadCatalog() {
  try {
    const saved = await cache()
    if (saved) return await unpack(saved.bytes, saved.manifest)
  } catch (err) { console.warn(err) }
  return unpack(new Uint8Array(await (await fetch('stations.pack')).arrayBuffer()),
    {sha256: bundled, revision: 1797408251})
}
async function download(name, max) {
  const url = releases + name
  const response = await fetch(desktop ? 'http://bridge.airdial.example/relay?url=' + encodeURIComponent(url) : url,
    {cache: 'no-store', credentials: 'omit', signal: AbortSignal.timeout(60000)})
  if (!response.ok) throw Error(tr('下载失败'))
  return limited(response.body, max)
}
async function updateCatalog(current) {
  const manifest = JSON.parse(new TextDecoder().decode(await download('manifest.json', 16384)))
  if (manifest.schema !== 3 || !/^[a-f0-9]{64}$/.test(manifest.sha256) ||
      !Number.isSafeInteger(manifest.revision) || !Number.isSafeInteger(manifest.stations) ||
      !Number.isSafeInteger(manifest.bytes) || manifest.bytes <= 0) throw Error(tr('清单格式不正确'))
  if (manifest.sha256 === current.sha256 || manifest.revision <= current.revision) return
  const bytes = await download('stations-' + manifest.sha256 + '.pack', 24 * 1024 * 1024)
  const result = await unpack(bytes, manifest)
  await cache({bytes, manifest})
  return result
}

// Run after node clients/build.mjs. Uses the bundled catalog and a temporary profile only.
import {chromium} from 'playwright'
import {readFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import {strict as assert} from 'node:assert'

const version = JSON.parse(readFileSync(new URL('package.json',import.meta.url))).version
const ext = fileURLToPath(new URL('../out/WanderDial-Chrome-Edge-'+version,import.meta.url))
const ctx = await chromium.launchPersistentContext('',{
  channel:process.env.TEST_CHANNEL || 'chromium', headless:true, offline:true,
  args:['--mute-audio','--load-extension='+ext,'--disable-extensions-except='+ext]
})
try {
  const errors = []
  ctx.on('weberror', e => errors.push(e.error().message))
  const worker = ctx.serviceWorkers()[0] || await ctx.waitForEvent('serviceworker',{timeout:12000})
  const url = new URL('index.html',worker.url()).href
  async function open() {
    const tab = await ctx.newPage()
    await tab.goto(url)
    await tab.locator('.station').first().waitFor({timeout:12000})
    return tab
  }
  const page = await open()
  await page.evaluate(() => {
    store('auto',false)
    const trio = ['A','B','C'].map(name => custom(name,'https://example.org/'+name))
    store('recent',trio)
    store('favorites',[trio[0],null,{...trio[0],sources:[]},trio[2]])
    store('volume',2)
    localStorage.setItem('last','{')
  })
  await page.reload()
  await page.locator('.station').first().waitFor()
  await page.click('[data-view=favorites]')
  assert.deepEqual(await page.locator('.info b').allTextContents(),['A','C'])
  assert.equal(await page.locator('#volume').inputValue(),'70')
  const history = await page.evaluate(() => {
    const order = []
    dispatch = (type,c) => {
      if (type !== 'play') return
      order.push(c.station.name)
      reflect({station:c.station,line:c.line,status:'live'})
    }
    selectView('recent')
    play(results[0])
    step(1)
    filter()
    step(1)
    step(1)
    step(-1)
    selectView('recent')
    return {order, reopened:results.map(item => item.name)}
  })
  assert.deepEqual(history,{order:['A','B','C','A','C'],reopened:['C','A','B']})
  const merged = await page.evaluate(() => {
    const mine = read('recent',[])[0]
    const old = {...mine,code:'CN',name:'Old'}
    const now = {...mine,code:'CN',name:'New'}
    store('favorites',[old,mine,now])
    store('recent',[now,old,mine])
    catalog.lookup.set(stationId(old),now)
    catalog.lookup.set(stationId(now),now)
    install(catalog)
    play(old)
    return ['recent','favorites'].map(k => read(k,[]).map(s => s.name))
  })
  assert.deepEqual(merged,[['New','C'],['New','C']])
  console.log('Saved data recovery, queue order, aliases and custom stations OK')
  const quota = await page.evaluate(() => {
    const before = localStorage.getItem('favorites')
    const original = Storage.prototype.setItem
    Storage.prototype.setItem = () => { throw new DOMException('Full','QuotaExceededError') }
    try {
      const station = custom('Quota','https://example.org/quota')
      toggle(station)
      play(station)
      return !favorite(station) && before === localStorage.getItem('favorites') &&
        state.station.name === 'Quota' && !$('toast').hidden
    } finally { Storage.prototype.setItem = original }
  })
  assert.equal(quota,true)
  console.log('Full storage leaves favorites intact and playback working')

  const second = await open()
  // Two pages have the same original version. Let the one with the newer manifest finish first.
  const versionBefore = await page.evaluate(() => catalog.manifest.revision)
  async function advance(tab, by) {
    return tab.evaluate(async by => {
      const manifest = {...catalog.manifest,revision:catalog.manifest.revision+by}
      const orig = download
      download = async () => new TextEncoder().encode(JSON.stringify(manifest))
      try { await updateCatalog(catalog.manifest); return true }
      catch { return false }
      finally { download = orig }
    }, by)
  }
  assert.equal(await advance(second,2),true)
  assert.equal(await advance(page,1),false)
  assert.equal(await page.evaluate(async () => (await cache()).manifest.revision),versionBefore+2)
  const bad = await second.evaluate(async () => {
    const before = catalog.manifest
    const bytes = new Uint8Array(await (await fetch('stations.pack')).arrayBuffer())
    bytes[4] ^= 1 // A different valid gzip header with identical SQLite contents.
    const next = {...before,revision:before.revision+1,sha256:sha256(bytes)}
    const cases = [
      {...next,stations:0,streams:0}, {...next,streams:undefined},
      {...next,bytes:0}, {...next,revision:before.revision-1}, {...next,revision:before.revision},
      {...next,streams:next.streams+1}, {...next,stations:next.stations+1}, {...next,sha256:'0'.repeat(64)}
    ]
    const accepted = []
    const orig = download
    try {
      for (const [i,m] of cases.entries()) {
        download = async name => name === 'manifest.json' ? new TextEncoder().encode(JSON.stringify(m)) : bytes
        try { await updateCatalog(before); accepted.push(i) } catch {}
      }
      const saved = await cache()
      if (saved.manifest.revision !== before.revision || sha256(saved.bytes) !== before.sha256)
        throw Error('A failed update replaced the cached catalog')
      download = async name => name === 'manifest.json' ? new TextEncoder().encode(JSON.stringify(next)) : bytes
      const installed = await updateCatalog(before)
      if (installed.manifest.revision !== next.revision) throw Error('Valid update rejected')
      return accepted
    } finally { download = orig }
  })
  assert.deepEqual(bad,[])
  await page.reload()
  await page.locator('.station').first().waitFor()
  assert.equal(await page.evaluate(() => catalog.manifest.revision),versionBefore+3)
  // All online requests below are simulated inside the offline browser.
  await page.click('#settings')
  assert.equal(await page.locator('#route').inputValue(),'auto')
  await page.selectOption('#language','en')
  assert.equal(await page.locator('#route option:checked').innerText(),'Automatic')
  const routeTest = await page.evaluate(async () => {
    const calls = []
    const original = download
    let blocked = 'github'
    const bytes = new Uint8Array(await (await fetch('stations.pack')).arrayBuffer())
    const next = {...catalog.manifest,revision:catalog.manifest.revision+1,sha256:sha256(bytes)}
    let header = catalog.manifest
    download = async (name,max,channel) => {
      const part = name === 'manifest.json' ? 'manifest' : 'pack'
      calls.push(channel+'/'+part)
      if (blocked === channel || blocked === channel+'/'+part) throw Error('Simulated failure')
      return part === 'manifest' ? new TextEncoder().encode(JSON.stringify(header)) : bytes
    }
    async function run(mode) {
      store('route',mode)
      await check(true)
      return [calls.splice(0), $('checked').textContent.includes('failed'),read('lastRoute','')]
    }
    try {
      const fallback = await run('auto')
      const direct = await run('github')
      const cdn = await run('cdn')
      blocked = 'github/pack'
      header = next
      const switched = await run('auto')
      return {fallback,direct,cdn,switched}
    } finally { download = original }
  })
  assert.deepEqual(routeTest,{
    fallback:[['github/manifest','cdn/manifest'],false,'cdn'],
    direct:[['github/manifest'],true,'cdn'],
    cdn:[['cdn/manifest'],false,'cdn'],
    switched:[['github/manifest','github/pack','cdn/pack'],false,'cdn']
  })
  await page.selectOption('#route','cdn')
  await page.reload()
  await page.locator('.station').first().waitFor()
  await page.click('#settings')
  assert.equal(await page.locator('#route').inputValue(),'cdn')
  await page.selectOption('#language','zh')
  assert.equal(await page.locator('#route option:checked').innerText(),'jsDelivr 镜像')
  const pack = readFileSync(ext+'/stations.pack')
  pack[4] ^= 2
  const {createHash} = await import('node:crypto')
  const next = await page.evaluate(() => ({...catalog.manifest,revision:catalog.manifest.revision+1}))
  next.sha256 = createHash('sha256').update(pack).digest('hex')
  async function offlineFile(header,body) {
    const buffer = Buffer.concat([Buffer.from(JSON.stringify(header)+'\n'),body])
    await page.locator('#offlineFile').setInputFiles({name:'stations.airdial',mimeType:'application/octet-stream',buffer})
    await page.waitForFunction(() => !document.querySelector('#update').disabled)
    return page.locator('#checked').textContent()
  }
  assert.match(await offlineFile(next,pack.subarray(1)),/无效/)
  assert.match(await offlineFile(next,pack),/已更新.*离线包/)
  assert.match(await offlineFile(next,pack),/已是最新/)
  pack[100] ^= 1
  assert.match(await offlineFile(next,pack),/无效/)
  assert.match(await offlineFile({...next,revision:versionBefore},pack),/无效/)
  assert.equal(await page.evaluate(async () => (await cache()).manifest.sha256),next.sha256)
  assert.equal(await page.evaluate(() => read('auto',true)),false)
  console.log('Direct, CDN, fallback, route persistence and offline file import OK')
  await page.click('#close')
  await page.bringToFront()
  // Headless tabs each report focus. Model a visible, unfocused second window.
  await second.evaluate(() => { document.hasFocus = () => false })
  await page.evaluate(() => {
    const station = custom('Test radio','https://example.invalid/a.mp3')
    station.sources.push(['https://example.invalid/b.mp3','MP3',128])
    play(station)
  })
  const failure = page.locator('#failure')
  await failure.waitFor({state:'visible',timeout:13000})
  await second.waitForFunction(() => state.status === 'failed')
  assert.equal(await second.locator('#failure').isVisible(),false)
  assert.equal(await page.locator('#line').getAttribute('title'),'切换源 2/2')
  assert.match(await page.locator('#failureReason').innerText(),/2 条线路/)
  await page.click('#dismissFailure')
  await page.evaluate(() => dispatch('state'))
  await second.evaluate(() => { delete document.hasFocus; window.dispatchEvent(new Event('focus')) })
  assert.equal(await second.locator('#failure').isVisible(),false)
  await second.close()
  assert.equal(await failure.isVisible(),false)
  await page.click('#play')
  await failure.waitFor({state:'visible',timeout:13000})
  await page.click('#chooseStream')
  assert.equal(await page.locator('#options button').count(),2)
  await page.click('#close')
  assert.equal(await failure.isVisible(),false)
  console.log('Failure card after exhaustion, dismissal and stream selection OK')
  assert.deepEqual(errors,[])
  console.log('Overlapping updates, invalid manifests, pack integrity, rollback and offline reload OK')
} finally { await ctx.close() }

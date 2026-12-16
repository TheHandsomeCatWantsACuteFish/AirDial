import {chromium} from 'playwright'
import {resolve} from 'node:path'
import {fileURLToPath} from 'node:url'
import {strict as assert} from 'node:assert'
process.chdir(fileURLToPath(new URL('.', import.meta.url)))
const ext = resolve('../out/AirDial-Chrome-Edge-0.1.3')
const dist = resolve('../build/clients')
const ctx = await chromium.launchPersistentContext('', {
  channel:process.env.TEST_CHANNEL || 'chromium', headless:true, args:['--mute-audio','--load-extension='+ext,'--disable-extensions-except='+ext],
  viewport:{width:1080,height:738}
})
try {
  ctx.on('weberror',e => console.log('Page error',e.error()))
  const sw = ctx.serviceWorkers()[0] || await ctx.waitForEvent('serviceworker',{timeout:12000})
  const origin = new URL(sw.url()).href.replace('worker.js','')
  console.log(origin)
  async function open(popup = false) {
    const p = await ctx.newPage()
    p.on('console',m => { if (['error','warning'].includes(m.type())) console.log(m.text().slice(0,230)) })
    if (popup) await p.setViewportSize({width:420,height:574})
    await p.goto(origin + (popup ? 'popup.html':'index.html'))
    await p.locator('.station').first().waitFor({timeout:10000})
    return p
  }
  let p = await open()
  const click = q => p.locator(q).first().click({timeout:4000})
  const status = () => p.locator('#status').textContent()
  const live = () => p.waitForFunction(() => document.querySelector('#status').textContent === '正在直播',null,{timeout:21000})
  console.log('catalog',await p.locator('#count').textContent())
  await p.screenshot({path:dist+'/full.png'})
  await click('#mute')
  await click('#play')
  await live()
  await p.waitForFunction(() => !document.querySelector('#update').disabled,null,{timeout:63000})
  console.log('HLS', await status(),await p.locator('#checked').textContent())
  assert.match(await p.locator('#checked').textContent(),/最新|已更新/)
  const cacheTest = await p.evaluate(async () => {
    const actual = await (await fetch('stations.pack')).arrayBuffer()
    const orig = download
    const valid = {schema:3, revision:catalog.manifest.revision+1, stations:catalog.stations.length,
       bytes:actual.byteLength, sha256:sha256(new Uint8Array(actual))}
    const old = {revision:0,sha256:'0'.repeat(64)}
    let candidate = new Uint8Array(actual)
    download = async name => name === 'manifest.json' ? new TextEncoder().encode(JSON.stringify(valid)) : candidate
    try {
      const success = await updateCatalog(old)
      candidate[0] ^= 1
      let rejected = false
      try { await updateCatalog(old) } catch (e) { rejected = /校验/.test(e.message) }
      const saved = await cache()
      return rejected && success.stations.length === valid.stations && sha256(saved.bytes) === valid.sha256
    } finally { download = orig }
  })
  assert.ok(cacheTest)
  console.log('catalog update and corrupt pack rollback OK')
  await click('.fav')
  await click('[data-view=favorites]')
  assert.equal(await p.locator('.station').count(),1)
  await click('[data-view=discover]')
  await p.locator('#search').fill('英国 BBC')
  await p.waitForTimeout(400)
  assert.ok((await p.locator('.station').count()) > 0)
  console.log('search',await p.locator('.station').first().innerText())
  await p.locator('#search').clear()
  await p.waitForTimeout(400)
  await p.evaluate(() => {
    const demo = compact(catalog.stations[4])
    demo.name = 'Test fallback'
    demo.sources.unshift(['https://radio.invalid/offline','MP3',0])
    play(demo)
  })
  await p.waitForFunction(() => document.querySelector('#title').textContent === 'Test fallback')
  await live()
  assert.match(await p.locator('#line').textContent(),/2\/4/)
  console.log('automatic fallback OK')
  await p.locator('.station').nth(4).click()
  await p.waitForFunction(() => document.querySelector('#title').textContent === 'Jazz24')
  await live()
  console.log('direct',await status())
  await p.close()
  await new Promise(r=>setTimeout(r,1600))
  p = await open(true)
  await p.screenshot({path:dist+'/popup.png'})
  assert.equal(await status(),'正在直播')
  assert.equal(await p.locator('#title').textContent(),'Jazz24')
  await click('#sleep')
  await click('#options button')
  await p.waitForTimeout(300)
  assert.equal(await p.locator('#sleep span').textContent(),'15分')
  await click('#line')
  assert.equal(await p.locator('#options button').count(),3)
  await click('#close')
  await click('#play')
  await p.waitForTimeout(300)
  assert.equal(await status(),'准备收听')
  await click('#add')
  await p.fill('#customName','Demo')
  await p.fill('#url','https://radio.example/test.mp3')
  await click('#customForm button')
  assert.match(await p.locator('.station').first().innerText(),/Demo/)
  await p.locator('.row button').last().click()
  await p.locator('#options button').last().click()
  assert.equal(await p.locator('.station').count(),0)
  console.log('background, favorites, timer, switching controls, custom list OK')
} finally {await ctx.close()}

import {chromium} from 'playwright'
import {readFileSync} from 'node:fs'
import {resolve} from 'node:path'
import {fileURLToPath} from 'node:url'
import {strict as assert} from 'node:assert'
process.chdir(fileURLToPath(new URL('.', import.meta.url)))
const version = JSON.parse(readFileSync('package.json','utf8')).version
const ext = resolve('../out/WanderDial-Chrome-Edge-'+version)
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
  const change = async (mode) => {
    await click('#settings')
    await p.selectOption('#language',mode)
    await click('#close')
  }
  const auto = await p.evaluate(() => systemLanguage() === 'zh' ? 'zh-CN' : 'en')
  assert.equal(await p.locator('html').getAttribute('lang'),auto)
  await change('en')
  assert.equal(await p.locator('#heading').textContent(),'Discover')
  assert.equal(await p.title(),'WanderDial')
  assert.equal(await p.locator('.brand').innerText(),'WanderDial')
  for (const width of [760, 800, 970, 1080]) {
    await p.setViewportSize({width,height:738})
    assert.ok(await p.locator('.brand').evaluate(el => el.scrollWidth <= el.clientWidth && el.offsetHeight < 60))
  }
  await p.selectOption('#region','CN')
  await p.selectOption('#area','北京')
  assert.equal(await p.locator('#area option:checked').textContent(),'Beijing')
  await change('zh')
  assert.equal(await p.locator('#area option:checked').textContent(),'北京')
  assert.equal(await p.title(),'世界之声 · WanderDial')
  assert.match(await p.locator('.brand').innerText(),/世界之声/)
  for (const width of [800,1080]) {
    await p.setViewportSize({width,height:738})
    assert.ok(await p.locator('.brand').evaluate(el => el.scrollWidth <= el.clientWidth && el.offsetHeight < 60))
  }
  const regions = [
    ['HK','香港','中国香港','Hong Kong, China'],
    ['MO','澳门','中国澳门','Macao, China'],
    ['TW','台湾','中国台湾','Taiwan, China']
  ]
  for (const [code,area,zh,en] of regions) {
    await p.selectOption('#region',code)
    assert.equal(await p.locator('#region option:checked').textContent(),zh)
    assert.ok((await p.locator('.info small').first().textContent()).startsWith(zh+' · '))
    await change('en')
    assert.equal(await p.locator('#region option:checked').textContent(),en)
    assert.ok((await p.locator('.info small').first().textContent()).startsWith(en+' · '))
    await p.fill('#search',en)
    await p.waitForTimeout(250)
    assert.ok(await p.locator('.station').count())
    await p.fill('#search','')
    await p.selectOption('#region','CN')
    if (await p.locator('#area option[value="'+area+'"]').count()) {
      await p.selectOption('#area',area)
      assert.equal(await p.locator('#area option:checked').textContent(),en)
      assert.ok((await p.locator('.info small').first().textContent()).startsWith(en+' · '))
    }
    await change('zh')
    assert.equal(await p.evaluate(area => areaName(area),area),zh)
  }
  console.log('Region labels verified in both languages for HK, MO and TW')
  await change('system')
  assert.equal(await p.locator('html').getAttribute('lang'),auto)
  await change('zh')
  await click('[data-view=discover]')
  console.log('catalog',await p.locator('#count').textContent())
  await p.screenshot({path:dist+'/full.png'})
  await click('#mute')
  await click('#play')
  await live()
  await p.waitForFunction(() => !document.querySelector('#update').disabled,null,{timeout:63000})
  console.log('HLS', await status(),await p.locator('#checked').textContent())
  // Switching the UI language redraws the last-check timestamp after a successful update.
  assert.ok(await p.evaluate(() => read('checked',0) > 0), 'Catalog check did not succeed')
  assert.doesNotMatch(await p.locator('#checked').textContent(),/失败/)
  const cacheTest = await p.evaluate(async () => {
    const actual = await (await fetch('stations.pack')).arrayBuffer()
    const orig = download
    const valid = {schema:3, revision:catalog.manifest.revision+1, stations:catalog.stations.length,
       streams:catalog.manifest.streams, bytes:actual.byteLength, sha256:sha256(new Uint8Array(actual))}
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
  // The first URL is intentionally invalid. Any of the three live backups can be offline.
  const recovered = await p.evaluate(() => ({line:state.line, url:state.station.sources[state.line][0]}))
  assert.ok(recovered.line >= 1 && recovered.line <= 3)
  assert.ok(!recovered.url.includes('radio.invalid'))
  assert.equal(await p.locator('#line').getAttribute('aria-label'),'切换源 '+(recovered.line+1)+'/4')
  console.log('automatic fallback OK, now on stream',recovered.line+1)
  await p.locator('.station').nth(4).click()
  await p.waitForFunction(() => document.querySelector('#title').textContent === 'Jazz24')
  await live()
  console.log('direct',await status())
  await change('en')
  assert.equal(await status(),'Live')
  const second = await open(true)
  assert.equal(await second.locator('#language').inputValue(),'en')
  await change('zh')
  await second.waitForFunction(() => document.documentElement.lang === 'zh-CN')
  await change('en')
  await second.waitForFunction(() => document.documentElement.lang === 'en')
  await second.close()
  assert.match(await p.locator('#line').getAttribute('aria-label'),/^Switch stream \d+\/3$/)
  await p.screenshot({path:dist+'/full-en.png'})
  await p.close()
  await new Promise(r=>setTimeout(r,1600))
  p = await open(true)
  // The station list can render before the offscreen player replies with its current state.
  await p.waitForFunction(() => document.querySelector('#status').textContent === 'Live',null,{timeout:10000})
  assert.equal(await status(),'Live')
  assert.equal(await p.locator('#language').inputValue(),'en')
  await p.screenshot({path:dist+'/popup-en.png'})
  await p.selectOption('#region','HK')
  await p.screenshot({path:dist+'/regions-en.png'})
  await p.selectOption('#region','')
  await click('#settings')
  await p.screenshot({path:dist+'/settings-en.png'})
  await p.selectOption('#language','zh')
  await click('#close')
  console.log('system mode, live language change, persistence and Chinese region filter OK')
  await p.screenshot({path:dist+'/popup.png'})
  assert.equal(await status(),'正在直播')
  assert.equal(await p.locator('#title').textContent(),'Jazz24')
  await click('#sleep')
  await click('#options button')
  await p.waitForTimeout(300)
  assert.equal(await p.locator('#sleep span').textContent(),'15分')
  assert.equal(await p.locator('#line').innerText(),'')
  assert.equal(await p.locator('#star + #line svg').count(),1)
  await click('#line')
  assert.equal(await p.locator('#options button').count(),3)
  assert.match(await p.locator('#line').getAttribute('aria-label'),/^切换源 \d+\/3$/)
  assert.equal(await p.locator('#options [aria-pressed=true]').count(),1)
  assert.match(await p.locator('.stream-hint').innerText(),/5 秒/)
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

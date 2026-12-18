// Run after building the extension. All inputs are local and audio is simulated.
import {chromium} from 'playwright'
import {fileURLToPath} from 'node:url'
import {readFileSync} from 'node:fs'
import assert from 'node:assert/strict'

const version = JSON.parse(readFileSync(new URL('package.json', import.meta.url))).version
const ext = fileURLToPath(new URL('../out/WanderDial-Chrome-Edge-'+version, import.meta.url))
const ctx = await chromium.launchPersistentContext('', {
  channel:process.env.TEST_CHANNEL || 'chromium', offline:true, headless:true,
  args:['--mute-audio','--load-extension='+ext,'--disable-extensions-except='+ext]
})
try {
  const worker = ctx.serviceWorkers()[0] || await ctx.waitForEvent('serviceworker',{timeout:12000})
  const page = await ctx.newPage()
  await page.goto(new URL('index.html', worker.url()).href)
  await page.locator('.station').first().waitFor()
  for (const language of ['zh','en']) {
    await page.evaluate(language => {
      store(pref,language)
      changeLanguage()
      const station = compact(catalog.stations[1])
      station.name = 'WanderDial · Very long station title · 音乐之声'.repeat(3)
      reflect({station,line:0,status:'live',until:Date.now()+7200000})
      $('region').value = 'CN'
      $('area').value = '北京'
      filter()
    }, language)
    for (const [width,height] of [[320,480],[360,545],[420,574],[585,320],[740,450],[760,520],[960,528],[970,530]]) {
      await page.setViewportSize({width,height})
      const issues = await page.evaluate(() => {
        const issues = []
        for (const q of ['body','aside','.brand','nav','.controls','header','.filters','.tools']) {
          const el = document.querySelector(q)
          if (el.scrollWidth > el.clientWidth+1) issues.push(q)
        }
        for (const id of ['prev','play','next','shuffle','star','line','sleep','mute']) {
          const b = $(id).getBoundingClientRect(), deck = $('deck').getBoundingClientRect()
          if (!b.width || b.left < deck.left || b.right > deck.right) issues.push(id)
        }
        if ($('list').clientHeight < 96) issues.push('list')
        if ($('title').scrollWidth <= $('title').clientWidth) issues.push('title not clipped')
        return issues
      })
      assert.deepEqual(issues,[],language+' '+width+'x'+height+' '+issues.join(', '))
    }
  }
  console.log('16 layout checks passed with long names and active sleep timer')
  await page.setViewportSize({width:320,height:360})
  await page.click('#settings')
  await page.locator('#offline').scrollIntoViewIfNeeded()
  assert.ok(await page.locator('#close').evaluate(el => el.getBoundingClientRect().y >= 0))
  await page.click('#close')
  await page.click('#add')
  const file = page.locator('#file')
  const playlist = '#EXTM3U\n#EXTINF:-1,Wrong\nftp://invalid.test/bad\nhttps://example.org/one\n' +
    '#EXTINF:-1,Radio\nhttps://example.org/two\n'.repeat(1001)
  await file.setInputFiles({name:'radio.m3u',mimeType:'audio/x-mpegurl',buffer:Buffer.from(playlist)})
  await page.waitForFunction(() => view === 'custom',{},{timeout:4500})
  assert.deepEqual(await page.locator('.info b').allTextContents(),['example.org','Radio'])
  assert.equal(await file.inputValue(),'')
  console.log('Scrollable dialog header, M3U deduplication and station labels OK')
} finally { await ctx.close() }

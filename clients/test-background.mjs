// Exercise the actual offscreen player with loopback streams that never send audio.
// Eight sources span the browser's 30-second silent-document lifetime.
import {chromium} from 'playwright'
import {fileURLToPath} from 'node:url'
import {readFileSync} from 'node:fs'
import {createServer} from 'node:http'
import assert from 'node:assert/strict'

const version = JSON.parse(readFileSync(new URL('package.json',import.meta.url))).version
const ext = fileURLToPath(new URL('../out/WanderDial-Chrome-Edge-'+version,import.meta.url))
const ctx = await chromium.launchPersistentContext('',{
  channel:process.env.TEST_CHANNEL || 'chromium', headless:true,
  args:['--mute-audio','--load-extension='+ext,'--disable-extensions-except='+ext]
})
const hits = new Set()
const server = createServer((req,res) => {
  hits.add(req.url)
  res.on('error',() => {})
})
try {
  await new Promise(resolve => server.listen(0,'127.0.0.1',resolve))
  const base = 'http://127.0.0.1:'+server.address().port+'/'
  const worker = ctx.serviceWorkers()[0] || await ctx.waitForEvent('serviceworker',{timeout:12000})
  const page = await ctx.newPage()
  await page.addInitScript(() => localStorage.setItem('auto','false'))
  await page.goto(new URL('index.html?popup',worker.url()).href)
  await page.locator('.station').first().waitFor()
  const tune = name => page.evaluate(({base,name}) => {
    const s = custom(name,base+name+'0.mp3')
    for (let i=1;i<8;i++) s.sources.push([base+name+i+'.mp3','MP3',0])
    play(s)
  },{base,name})
  await tune('silent')
  await page.waitForFunction(() => state.status === 'loading')
  await page.evaluate(() => dispatch('sleep',{minutes:2}))
  const deadline = await page.evaluate(() => state.until)
  assert.ok(deadline > Date.now())
  await page.waitForFunction(() => state.line === 7,null,{timeout:47000})
  assert.equal(await page.evaluate(() => state.until),deadline)
  await page.locator('#failure').waitFor({timeout:9000})
  assert.deepEqual([...hits],Array.from({length:8},(_,i) => '/silent'+i+'.mp3'))
  assert.equal(await page.evaluate(() => state.status),'failed')
  await page.click('#dismissFailure')
  console.log('Eight silent streams exhausted, sleep deadline preserved and failure shown')

  for (const action of ['stop','sleep']) {
    await tune(action)
    await page.waitForFunction(name => state.status === 'loading' && state.station.name === name,action)
    // Reproduce a reclaimed audio document just before the user stops playback.
    await page.evaluate(() => chrome.offscreen.closeDocument())
    await page.evaluate(type => dispatch(type,{minutes:0.01}),action)
    await page.waitForTimeout(5600)
    assert.equal(await page.evaluate(() => state.status),'idle')
    assert.ok(!hits.has('/'+action+'1.mp3'))
    assert.equal(await page.locator('#failure').isVisible(),false)
  }
  await page.evaluate(base => {
    play(custom('first',base+'first.mp3'))
    play(custom('last',base+'last.mp3'))
    return dispatch('stop')
  },base)
  await page.evaluate(() => dispatch('state'))
  assert.deepEqual(await page.evaluate(() => [state.station.name,state.status]),['last','idle'])
  console.log('Stop, sleep and rapid commands never restart a stopped stream')
} finally {
  server.closeAllConnections()
  server.close()
  await ctx.close()
}

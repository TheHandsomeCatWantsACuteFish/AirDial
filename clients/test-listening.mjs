// Real audio decode in a muted, temporary extension profile. No public station needed.
import {chromium} from 'playwright'
import {fileURLToPath} from 'node:url'
import {readFileSync} from 'node:fs'
import {createServer} from 'node:http'
import assert from 'node:assert/strict'

const version = JSON.parse(readFileSync(new URL('package.json',import.meta.url))).version
const ext = fileURLToPath(new URL('../out/WanderDial-Chrome-Edge-'+version,import.meta.url))
const ctx = await chromium.launchPersistentContext('', {
  channel:process.env.TEST_CHANNEL || 'chromium',headless:true,
  args:['--mute-audio','--load-extension='+ext,'--disable-extensions-except='+ext]
})
const wave = Buffer.alloc(44 + 16000 * 25)
wave.write('RIFF')
wave.writeUInt32LE(wave.length-8,4)
wave.write('WAVEfmt ',8)
wave.writeUInt32LE(16,16)
wave.writeUInt16LE(1,20)
wave.writeUInt16LE(1,22)
wave.writeUInt32LE(8000,24)
wave.writeUInt32LE(16000,28)
wave.writeUInt16LE(2,32)
wave.writeUInt16LE(16,34)
wave.write('data',36)
wave.writeUInt32LE(wave.length-44,40)
for (let i=44;i<wave.length;i+=2) wave.writeInt16LE(Math.round(Math.sin(i*.17)*300),i)
const hits = []
const server = createServer((req,res) => {
  hits.push(req.url)
  if (req.url === '/broken') return res.writeHead(404).end()
  res.writeHead(200,{'Content-Type':'audio/wav','Cache-Control':'no-store','Content-Length':wave.length})
  res.end(wave)
})
try {
  await new Promise(resolve => server.listen(0,'127.0.0.1',resolve))
  const base = 'http://127.0.0.1:'+server.address().port
  const worker = ctx.serviceWorkers()[0] || await ctx.waitForEvent('serviceworker',{timeout:12000})
  const url = new URL('index.html',worker.url()).href
  const page = await ctx.newPage()
  await page.addInitScript(() => localStorage.setItem('auto','false'))
  await page.goto(url)
  await page.locator('.station').first().waitFor()
  await page.evaluate(base => {
    const station = custom('Local FM',base+'/broken')
    station.sources.push([base+'/good','WAV',128])
    insert([station,custom('Next FM',base+'/next')])
  },base)
  const live = name => page.waitForFunction(name => state.station.name === name && state.status === 'live',name,{timeout:8500})
  await page.locator('.station').first().click()
  await live('Local FM')
  assert.ok(hits.includes('/broken'))
  assert.equal(await page.locator('#streamPosition').textContent(),'2/2')
  const history = () => page.evaluate(() => read('recent',[]).map(s => [s.name,s.lastLine]))
  assert.deepEqual(await history(),[['Local FM',1]])
  await page.click('#star')
  const before = hits.length
  await page.locator('.station').first().click()
  await page.waitForTimeout(450)
  assert.equal(hits.length,before)
  await page.click('#next')
  await live('Next FM')
  await page.click('#play')
  await page.waitForFunction(() => state.status === 'idle')
  await page.reload()
  await page.locator('.station').first().waitFor()
  await page.click('[data-view=favorites]')
  hits.length = 0
  await page.locator('.station').first().click()
  await live('Local FM')
  assert.equal(hits[0],'/good')
  assert.ok(!hits.includes('/broken'))
  assert.deepEqual(await history(),[['Local FM',1],['Next FM',0]])
  await page.click('#line')
  await page.locator('#options button').first().click()
  await page.waitForFunction(() => state.line === 0 || state.status === 'loading')
  await live('Local FM')
  assert.ok(hits.includes('/broken'))
  assert.equal(await page.locator('#streamPosition').textContent(),'2/2')
  console.log('Audio decode, fallback, favorite replay after reload, manual override and no restart OK')
} finally {
  await ctx.close()
  server.closeAllConnections()
  server.close()
}

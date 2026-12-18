// Run the same player that ships in WebView2 and the extension with a deterministic clock.
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {runInNewContext} from 'node:vm'

let now = 0, audio
const timers = new Set()
function advance(ms) {
  const end = now + ms
  for (;;) {
    const timer = [...timers].sort((a,b) => a.time-b.time)[0]
    if (!timer || timer.time > end) break
    now = timer.time
    timers.delete(timer)
    timer.fn()
  }
  now = end
}
class Audio {
  currentTime = 0
  constructor() { audio = this }
  play() { return Promise.resolve() }
  pause() {}
  removeAttribute() {}
  load() {}
}
const window = {chrome:{webview:{}}, dispatchEvent() {}}
const keys = {}
const mediaSession = {setActionHandler(key,action) { keys[key] = action }}
runInNewContext(readFileSync(new URL('ui/player.js',import.meta.url),'utf8'), {
  Audio, window, navigator:{mediaSession}, MediaMetadata:class {}, URL, location:{href:'https://example.org/'},
  CustomEvent:class {}, Hls:{DefaultConfig:{loader:class {}}},
  performance:{now:() => now},
  setTimeout(fn,ms) {
    const timer = {fn,time:now+ms}
    timers.add(timer)
    return timer
  },
  clearTimeout(timer) { timers.delete(timer) }
})
const command = window.radioCommand
const state = () => command({type:'state'})
const play = (line=0,count=3) => command({type:'play',line,volume:.5,station:{
  name:'Test',sources:Array.from({length:count}, (_,i) => ['https://example.org/'+i,'MP3',128])
}})

play()
const initial = audio
for (let i = 0; i < 4; i++) { advance(1000); audio.onwaiting() }
advance(999)
assert.equal(state().line,0)
advance(1)
assert.equal(state().line,1)
initial.onerror()
initial.onplaying()
assert.equal(state().status,'loading')
assert.equal(state().line,1)
advance(5000)
assert.equal(state().line,2)
advance(5000)
assert.equal(state().status,'failed')
assert.equal(timers.size,0)
keys.play()
assert.equal(state().line,0)
assert.equal(state().failureId,null)
keys.pause()
assert.equal(timers.size,0)

// A hard error takes the fast path to the immediate next URL, even before 5 seconds.
play()
audio.onerror(new Error('offline'))
advance(400)
assert.equal(state().line,1)
assert.equal(audio.src,'https://example.org/1')

// A playing event alone is insufficient. Playback must keep moving.
play(2)
audio.onplaying()
for (let i = 1; i <= 35; i++) {
  advance(1000)
  audio.currentTime = i
  audio.ontimeupdate()
  assert.equal(state().line,2)
}
advance(4999)
assert.equal(state().status,'live')
advance(1)
assert.equal(state().line,0)
audio.onplaying()
audio.onwaiting()
advance(4800)
audio.currentTime = 1
audio.onplaying()
advance(4999)
assert.equal(state().line,0)
advance(1)
assert.equal(state().line,1)

play()
advance(4000)
play(1)
advance(4999)
assert.equal(state().line,1)
command({type:'stop'})
advance(6000)
assert.equal(state().status,'idle')
assert.equal(state().line,1)
play(0,1)
advance(5000)
assert.equal(state().status,'loading')
advance(5000)
assert.equal(state().status,'failed')
play()
command({type:'sleep',minutes:0.05})
advance(6000)
assert.equal(state().status,'idle')
assert.equal(timers.size,0)
console.log('5s startup and playback stalls, retries, manual changes, stop and sleep OK')

const original = {name:'One',code:'FR',sources:[['https://example.org/a','MP3',0],['https://example.org/b','MP3',0]]}
const newer = {name:'FM',code:'FR',sources:[original.sources[1],['https://example.org/c','MP3',0]]}
const final = {...newer,sources:[newer.sources[1]]}
const update = (old,station,revision) =>
  command({type:'catalog',code:old.code,name:old.name,station,revision})
command({type:'play',station:original,line:1,volume:.7,revision:1})
const uninterrupted = audio
audio.onplaying()
advance(3000)
update(original,newer,2)
assert.equal(state().station,newer)
assert.equal(state().line,0)
update(newer,original,1)
assert.equal(state().station,newer)
update(newer,final,3)
assert.equal(audio,uninterrupted)
assert.equal(state().replacement,final)
advance(1999)
assert.equal(state().status,'live')
advance(1)
assert.equal(state().station,final)
assert.equal(state().line,0)
assert.equal(audio.src,'https://example.org/c')
advance(5000)
assert.equal(state().status,'loading')
advance(5000)
assert.equal(state().status,'failed')
command({type:'play',station:original,line:1,volume:.7,revision:1})
update(original,final,3)
command({type:'stop'})
assert.equal(state().station,final)
assert.equal(state().line,0)
assert.equal(timers.size,0)
console.log('Media buttons, catalog reorder, removed streams and stale updates OK')

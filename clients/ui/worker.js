const url = chrome.runtime.getURL('audio.html')
let commands = Promise.resolve(), pending, guard, failure

// Serialize commands so a stop or manual selection cannot overtake a cold start.
function enqueue(task) {
  const result = commands.then(task)
  commands = result.catch(() => {})
  return result
}

function track(msg) {
  clearTimeout(guard)
  failure = msg.state.status === 'failed' ? msg.state : null
  pending = msg.state.status === 'loading' ? msg : null
  if (pending) guard = setTimeout(() => checkTimeout(msg), msg.stallMs + 150)
}

// Chromium can remove the audio document after 30 s of silence, even if
// there are more streams to try. Only take over after its own deadline.
function checkTimeout(msg) {
  enqueue(async () => {
    if (pending !== msg) return
    const result = await forward({type:'resumeTimeout', state:msg.state, attempts:msg.attempts}, msg)
    if (pending === msg && !result) guard = setTimeout(() => checkTimeout(msg), 1000)
  }).catch(() => {
    if (pending !== msg) return
    const state = {...msg.state, status:'failed', failureId:Date.now(), until:0}
    track({state})
    chrome.runtime.sendMessage({to:'ui',state}).catch(() => {})
  })
}

async function forward(command, recovery) {
  const found = await chrome.runtime.getContexts({contextTypes: ['OFFSCREEN_DOCUMENT'], documentUrls: [url]})
  if (recovery && (pending !== recovery || found.length)) return null
  if (pending && command.type === 'volume') pending.state.volume = command.volume
  if (pending && command.type === 'sleep') {
    pending.state.until = command.minutes ? Date.now() + command.minutes * 60000 : 0
  }
  if (!found.length) {
    if (!recovery && command.type !== 'play') {
      if (command.type === 'stop') {
        const state = pending?.state || failure
        track({state:{status:'idle'}})
        if (state) {
          const stopped = {...state,status:'idle',until:0,failureId:null}
          chrome.runtime.sendMessage({to:'ui',state:stopped}).catch(() => {})
          return stopped
        }
      }
      return pending?.state || failure
    }
    await chrome.offscreen.createDocument({
      url, reasons: ['AUDIO_PLAYBACK'], justification: '在电台弹窗关闭后继续收听直播'
    })
  }
  return chrome.runtime.sendMessage({to: 'player', command})
}

chrome.runtime.onMessage.addListener((msg, sender, reply) => {
  if (sender.id !== chrome.runtime.id) return
  if (msg.to === 'ui' && sender.url === url) return track(msg)
  if (msg.to !== 'radio') return
  enqueue(() => forward(msg.command)).then(reply, err => reply({error: err.message}))
  return true
})

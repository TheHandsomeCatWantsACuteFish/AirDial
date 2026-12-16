let opening

async function forward(command) {
  const url = chrome.runtime.getURL('audio.html')
  const found = await chrome.runtime.getContexts({contextTypes: ['OFFSCREEN_DOCUMENT'], documentUrls: [url]})
  if (!found.length && !opening) {
    if (command.type !== 'play') return null
    opening = chrome.offscreen.createDocument({
      url, reasons: ['AUDIO_PLAYBACK'], justification: '在电台弹窗关闭后继续收听直播'
    }).finally(() => { opening = null })
  }
  await opening
  return chrome.runtime.sendMessage({to: 'player', command})
}

chrome.runtime.onMessage.addListener((msg, sender, reply) => {
  if (sender.id !== chrome.runtime.id || msg.to !== 'radio') return
  forward(msg.command).then(reply, err => reply({error: err.message}))
  return true
})

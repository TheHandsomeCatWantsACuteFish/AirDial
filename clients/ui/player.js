(() => {
  const desktop = !!window.chrome?.webview
  if (!desktop && location.pathname !== '/audio.html') return
  const state = {status: 'idle', station: null, line: 0, until: 0, volume: 0.7}
  let audio, hls, watch, sleep, attempts = 0
  function send(status) {
    state.status = status
    if (desktop) window.dispatchEvent(new CustomEvent('tuned', {detail: {...state}}))
    else chrome.runtime.sendMessage({to: 'ui', state}).catch(() => {})
    if (navigator.mediaSession) navigator.mediaSession.playbackState = status === 'live' ? 'playing' : 'paused'
  }
  function clearStream() {
    clearTimeout(watch)
    if (!audio) return
    const old = audio
    audio = null
    hls?.destroy()
    hls = null
    old.pause()
    old.removeAttribute('src')
    old.load()
  }
  function stop(status = 'idle') {
    clearStream()
    clearTimeout(sleep)
    state.until = 0
    send(status)
  }
  // Keep original URLs for HLS relative references. Only the transport uses the Windows bridge.
  class WindowsLoader extends Hls.DefaultConfig.loader {
    load(ctx, config, callbacks) {
      const original = ctx.url
      ctx.url = 'http://bridge.airdial.example/relay?url=' + encodeURIComponent(original)
      super.load(ctx, config, {...callbacks, onSuccess(response, stats, context, xhr) {
        context.url = original
        response.url = xhr?.getResponseHeader('X-Final-Url') || original
        callbacks.onSuccess(response, stats, context, xhr)
      }})
    }
  }
  function tune() {
    clearStream()
    const {station, line} = state
    const [url, format] = station.sources[line]
    const a = audio = new Audio()
    a.volume = state.volume
    send('loading')
    function fail() {
      if (audio !== a) return
      clearStream()
      if (++attempts >= Math.max(2, station.sources.length)) return stop('failed')
      state.line = (state.line + 1) % station.sources.length
      send('loading')
      watch = setTimeout(tune, 400)
    }
    function timeout() {
      if (audio !== a) return
      clearTimeout(watch)
      watch = setTimeout(fail, 15000)
    }
    function start() {
      if (audio === a) a.play().catch(fail)
    }
    a.onplaying = () => {
      if (audio !== a) return
      clearTimeout(watch)
      send('live')
      // Re-enable the full fallback cycle only once playback has been stable.
      watch = setTimeout(() => { attempts = 0 }, 30000)
    }
    a.onerror = a.onended = fail
    a.onwaiting = timeout
    timeout()
    if (navigator.mediaSession) {
      navigator.mediaSession.metadata = new MediaMetadata({title: station.name, artist: '波间 · AirDial',
        artwork: [{src: new URL('128.png', location.href).href, sizes: '128x128', type: 'image/png'}]})
      navigator.mediaSession.setActionHandler('pause', () => stop())
      navigator.mediaSession.setActionHandler('play', () => { attempts = 0; tune() })
    }
    if (!/^https?:\/\//i.test(url)) return fail()
    if (format === 'HLS' && Hls.isSupported()) {
      hls = new Hls({enableWorker: false, maxBufferLength: 20, backBufferLength: 0,
        ...(desktop ? {loader: WindowsLoader} : {})})
      hls.on(Hls.Events.ERROR, (_, e) => { if (e.fatal) fail() })
      hls.on(Hls.Events.MANIFEST_PARSED, start)
      hls.attachMedia(a)
      hls.loadSource(url)
    } else {
      a.src = url
      start()
    }
  }
  function command(c) {
    switch (c.type) {
      case 'play':
        state.station = c.station
        state.line = c.line || 0
        attempts = 0
        state.volume = c.volume
        tune()
        break
      case 'stop': stop(); break
      case 'volume':
        state.volume = c.volume
        if (audio) audio.volume = c.volume
        break
      case 'sleep':
        clearTimeout(sleep)
        state.until = c.minutes ? Date.now() + c.minutes * 60000 : 0
        if (c.minutes) sleep = setTimeout(() => stop(), c.minutes * 60000)
        send(state.status)
        break
    }
    return {...state}
  }
  if (desktop) window.radioCommand = command
  else chrome.runtime.onMessage.addListener((msg, sender, reply) => {
    if (sender.id === chrome.runtime.id && msg.to === 'player') reply(command(msg.command))
  })
})()

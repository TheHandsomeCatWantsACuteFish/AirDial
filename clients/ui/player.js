(() => {
  const desktop = !!window.chrome?.webview
  if (!desktop && location.pathname !== '/audio.html') return
  const state = {status: 'idle', station: null, line: 0, until: 0, volume: 0.7}
  const STALL_MS = 5000
  let audio, hls, watch, stable, sleep, attempts = 0
  function send(status) {
    state.status = status
    state.switching = status === 'loading' && attempts > 0
    if (desktop) window.dispatchEvent(new CustomEvent('tuned', {detail: {...state}}))
    else chrome.runtime.sendMessage({to: 'ui', state, attempts, stallMs: STALL_MS}).catch(() => {})
    if (navigator.mediaSession) navigator.mediaSession.playbackState = status === 'live' ? 'playing' : 'paused'
  }
  function clearStream() {
    clearTimeout(watch)
    clearTimeout(stable)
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
    useReplacement()
    clearTimeout(sleep)
    state.until = 0
    state.failureId = status === 'failed' ? Date.now() : null
    send(status)
  }
  function useReplacement() {
    if (!state.replacement) return false
    state.station = state.replacement
    state.replacement = null
    state.line = attempts = 0
    return true
  }
  function setSleep(until) {
    clearTimeout(sleep)
    state.until = until
    if (until) sleep = setTimeout(() => stop(), Math.max(0, until - Date.now()))
  }
  function nextStream(stalled) {
    clearStream()
    if (!useReplacement()) {
      if (++attempts >= Math.max(2, state.station.sources.length)) return stop('failed')
      state.line = (state.line + 1) % state.station.sources.length
    }
    if (stalled) return tune()
    send('loading')
    watch = setTimeout(tune, state.station.sources.length > 1 ? 150 : 400)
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
    function fail(stalled = false) {
      if (audio === a) nextStream(stalled)
    }
    // Track actual progress, not network events. A stalled stream may still
    // send manifest updates or repeated waiting/playing events.
    let progressAt = performance.now()
    let position = a.currentTime
    let started = false
    function progress() {
      if (audio !== a || !started || a.seeking || a.currentTime === position) return
      position = a.currentTime
      progressAt = performance.now()
    }
    function checkProgress() {
      if (audio !== a) return
      progress()
      const remaining = STALL_MS - (performance.now() - progressAt)
      if (remaining <= 0) fail(true)
      else watch = setTimeout(checkProgress, remaining)
    }
    function start() {
      if (audio === a) a.play().catch(() => fail())
    }
    a.onplaying = () => {
      if (audio !== a) return
      started = true
      progress()
      send('live')
      // Re-enable the full fallback cycle only once playback has been stable.
      clearTimeout(stable)
      stable = setTimeout(() => { if (audio === a) attempts = 0 }, 30000)
    }
    a.onerror = a.onended = () => fail()
    a.ontimeupdate = progress
    a.onwaiting = () => {
      if (audio !== a) return
      progress()
      clearTimeout(stable)
      if (state.status !== 'loading') send('loading')
    }
    watch = setTimeout(checkProgress, STALL_MS)
    if (navigator.mediaSession) {
      navigator.mediaSession.metadata = new MediaMetadata({title: station.name, artist: 'WanderDial',
        artwork: [{src: new URL('128.png', location.href).href, sizes: '128x128', type: 'image/png'}]})
      navigator.mediaSession.setActionHandler('pause', () => stop())
      navigator.mediaSession.setActionHandler('play', () => {
        if (state.status === 'failed') state.line = 0
        state.failureId = null
        attempts = 0
        tune()
      })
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
      case 'catalog': {
        const old = state.replacement || state.station
        if (!old?.code || c.code !== old.code || c.name !== old.name ||
            c.revision <= (state.revision || 0)) break
        const url = state.station.sources[state.line][0]
        const index = c.station.sources.findIndex(route => route[0] === url)
        state.revision = c.revision
        if (index < 0 && audio) {
          // Retire a removed URL only after playback stops or stalls.
          state.replacement = c.station
        } else {
          if (JSON.stringify(state.station.sources) !== JSON.stringify(c.station.sources)) attempts = 0
          state.replacement = null
          state.station = c.station
          state.line = Math.max(0,index)
        }
        send(state.status)
        break
      }
      case 'resumeTimeout':
        // The old extension audio document was reclaimed during this attempt.
        // Keep the original deadline and count this timeout exactly once.
        if (state.station || desktop) break
        Object.assign(state,c.state)
        attempts = c.attempts
        if (state.until && state.until <= Date.now()) stop()
        else {
          setSleep(state.until)
          nextStream(true)
        }
        break
      case 'play':
        state.revision = c.revision || 0
        state.replacement = null
        state.failureId = null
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
        setSleep(c.minutes ? Date.now() + c.minutes * 60000 : 0)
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

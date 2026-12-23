// Fast-forwards "please wait N seconds" countdowns.
//
// Timers that tick roughly once per second (or faster) are wrapped. When a tick
// makes a visible number count down by one, inside something that looks like a
// waiting page, its callback is replayed quickly until the count ends. Clocks,
// sale timers, quizzes, OTP and payment timers are left alone.
const installCountdownSkipper = () => {
  const W = window
  const nativeSetInterval = W.setInterval.bind(W)
  const nativeSetTimeout = W.setTimeout.bind(W)
  const nativeClear = W.clearTimeout.bind(W)
  const NativeDate = W.Date
  const dateNow = NativeDate.now.bind(NativeDate)
  const perfNow = W.performance.now.bind(W.performance)

  const MIN_DELAY = 50
  const MAX_DELAY = 1100
  const MAX_SECONDS = 180
  const PUMP_MS = 16
  const VIRTUAL_MS_PER_PUMP = 1000
  // Stop once this much virtual time passes without the number moving.
  const MAX_IDLE_MS = 3500
  const ASYNC_WINDOW_MS = 60

  const WAIT_ATTR = /count[-_]?down|counter|timer|wait|tunggu|second|detik|skip|delay|remaining|\bsec\b/i
  const WAIT_TEXT = /wait|second|tunggu|detik|skip|lewati|redirect|link|download|unduh|continue|lanjut|please|mohon|generat|ready|siap/i
  const DENY = /quiz|kuis|exam|ujian|\botp\b|resend|kirim ulang|(verification|verifikasi) code|kode verifikasi|auction|lelang|\bbid\b|\bsale\b|promo|\bdeal|checkout|sesi|session|log ?out|expir|k[ae]dalu?warsa|payment|pembayaran|bayar/i
  const DENY_TITLE = /quiz|kuis|exam|ujian|lelang|auction/i
  const LONG_UNITS = /\d\s*(days?|hours?|hrs?|hari|jam|minutes?|mins?|menit)\b/i

  const timers = new Map()
  let current = null
  let last = null
  let lastAt = 0
  let skew = 0
  let clockHooked = false
  let observer = null

  const hookClock = () => {
    if (clockHooked) return
    clockHooked = true
    const now = new Proxy(NativeDate.now, { apply: () => dateNow() + skew })
    const SkewedDate = new Proxy(NativeDate, {
      construct: (target, args, newTarget) =>
        Reflect.construct(
          target,
          args.length ? args : [dateNow() + skew],
          newTarget === SkewedDate ? target : newTarget,
        ),
      apply: () => new NativeDate(dateNow() + skew).toString(),
      get: (target, key) => (key === 'now' ? now : Reflect.get(target, key)),
    })
    W.Date = SkewedDate
    W.performance.now = new Proxy(W.performance.now, { apply: () => perfNow() + skew })
  }

  // Returns [before, after] in seconds when exactly one number changed.
  const readStep = (before, after) => {
    if (!before || !after || before.length > 200 || after.length > 200) return null
    const clock = /(?:(\d+)\s*:\s*)?(\d+)\s*:\s*(\d{2})/
    const seconds = (match) => (+match[1] || 0) * 3600 + +match[2] * 60 + +match[3]
    const a = before.match(clock)
    const b = after.match(clock)
    if (a && b) return [seconds(a), seconds(b)]
    const x = before.match(/\d+/g)
    const y = after.match(/\d+/g)
    if (!x || !y || x.length !== y.length) return null
    const shape = (text) => text.replace(/\d+/g, '#').replace(/s\b/g, '').trim()
    if (shape(before) !== shape(after)) return null
    const changed = x.map((_, i) => i).filter((i) => x[i] !== y[i])
    return changed.length === 1 ? [+x[changed[0]], +y[changed[0]]] : null
  }

  const looksLikeWaiting = (element) => {
    let positive = false
    for (let node = element, depth = 0; node && depth < 5; node = node.parentElement, depth++) {
      if (node === document.body || node === document.documentElement) break
      const attrs = `${node.id} ${node.getAttribute('class') || ''}`
      if (DENY.test(attrs)) return false
      if (WAIT_ATTR.test(attrs)) positive = true
      const text = node.textContent || ''
      if (text.length > 400) continue
      if (DENY.test(text) || LONG_UNITS.test(text)) return false
      const clock = text.match(/(\d+)\s*:\s*(\d{2})(?:\s*:\s*\d{2})?/)
      if (clock && (clock[0].split(':').length > 2 || +clock[1] * 60 + +clock[2] > MAX_SECONDS)) {
        return false
      }
      if (WAIT_TEXT.test(text) || WAIT_TEXT.test(node.value || '')) positive = true
    }
    return positive && !DENY_TITLE.test(document.title)
  }

  const stop = (chain, revertClock) => {
    if (!chain.boosting) return
    chain.boosting = false
    if (chain.pump) nativeClear(chain.pump)
    chain.pump = 0
    if (revertClock) {
      skew = chain.startSkew
      chain.rejected = true
    }
  }

  const start = (chain) => {
    chain.boosting = true
    chain.startSkew = skew
    chain.idleMs = 0
    hookClock()
    for (const timer of timers.values()) {
      if (timer.chain !== chain) continue
      if (timer.repeat) {
        chain.pump = nativeSetInterval(() => {
          for (let ms = 0; ms < VIRTUAL_MS_PER_PUMP && chain.boosting; ms += timer.delay) {
            if (!timers.has(timer.id)) return stop(chain, false)
            tick(timer)
          }
        }, PUMP_MS)
      } else {
        nativeClear(timer.nativeId)
        timer.nativeId = nativeSetTimeout(() => tick(timer), PUMP_MS)
      }
    }
  }

  const inspectStep = (chain, before, after, element) => {
    const step = readStep(before, after)
    if (!step || !element || !element.isConnected) return
    const drop = step[0] - step[1]
    if (chain.boosting) {
      if (drop > 0) chain.idleMs = 0
      // The number jumped back up (e.g. 0 -> 59): this was a clock, not a wait.
      else if (drop < 0) stop(chain, drop < -5)
      return
    }
    if (chain.rejected || drop < 1 || drop > 2 || step[1] > MAX_SECONDS) return
    if (looksLikeWaiting(element)) start(chain)
  }

  const inspect = (records, chain) => {
    if (!chain) return
    for (const record of records) {
      const target = record.target
      if (record.type === 'characterData') {
        inspectStep(chain, record.oldValue, target.data, target.parentElement)
      } else if (record.type === 'attributes') {
        inspectStep(chain, record.oldValue, target.getAttribute('value'), target)
      } else if (record.removedNodes.length && record.addedNodes.length) {
        const text = (nodes) => Array.from(nodes, (node) => node.textContent).join('')
        inspectStep(chain, text(record.removedNodes), text(record.addedNodes), target)
      }
    }
  }

  const observe = () => {
    if (observer) return
    // Frameworks render after the timer callback returns, so late mutations are
    // credited to the most recent tick.
    observer = new MutationObserver((records) => {
      inspect(records, perfNow() - lastAt < ASYNC_WINDOW_MS ? last : null)
    })
    observer.observe(document, {
      subtree: true,
      childList: true,
      characterData: true,
      characterDataOldValue: true,
      attributeFilter: ['value'],
      attributeOldValue: true,
    })
  }

  const tick = (timer) => {
    const chain = timer.chain
    if (!timer.repeat) timers.delete(timer.id)
    if (chain.boosting) {
      skew += timer.delay
      chain.idleMs += timer.delay
      if (chain.idleMs > MAX_IDLE_MS) stop(chain, false)
    }
    inspect(observer.takeRecords(), null)
    current = last = chain
    try {
      timer.callback.apply(W, timer.args)
    } finally {
      current = null
      lastAt = perfNow()
      inspect(observer.takeRecords(), chain)
    }
  }

  const wrapSetter = (repeat) => ({
    apply(target, thisArg, args) {
      const [callback, delay, ...rest] = args
      const ms = +delay
      if (typeof callback !== 'function' || !(ms >= MIN_DELAY && ms <= MAX_DELAY)) {
        return Reflect.apply(target, thisArg, args)
      }
      observe()
      // A timeout scheduled by a tick continues the same countdown.
      const parent = current || (perfNow() - lastAt < ASYNC_WINDOW_MS ? last : null)
      const chain = !repeat && parent && !parent.repeat
        ? parent
        : { repeat, boosting: false, rejected: false, idleMs: 0, startSkew: 0, pump: 0 }
      const timer = { callback, args: rest, delay: ms, repeat, chain, id: 0, nativeId: 0 }
      timer.nativeId = Reflect.apply(target, thisArg, [
        () => tick(timer),
        chain.boosting ? PUMP_MS : ms,
      ])
      timer.id = timer.nativeId
      timers.set(timer.id, timer)
      return timer.id
    },
  })

  const clearHandler = {
    apply(target, thisArg, args) {
      const timer = timers.get(+args[0])
      if (!timer) return Reflect.apply(target, thisArg, args)
      timers.delete(timer.id)
      nativeClear(timer.nativeId)
      if (timer.repeat) stop(timer.chain, false)
    },
  }

  W.setInterval = new Proxy(W.setInterval, wrapSetter(true))
  W.setTimeout = new Proxy(W.setTimeout, wrapSetter(false))
  W.clearInterval = new Proxy(W.clearInterval, clearHandler)
  W.clearTimeout = new Proxy(W.clearTimeout, clearHandler)
}

// Runs at document start in every frame, after procedural.js and countdown.js.
// `__POV_BRIDGE__` and `__POV_MARK__` are replaced with random per-process names.
const runContentScript = () => {
  const bridge = window.__POV_BRIDGE__
  if (!bridge) return
  // Pages must never reach the bridge.
  delete window.__POV_BRIDGE__

  // about:blank and srcdoc frames inherit the nearest http(s) ancestor.
  const documentUrl = () => {
    try {
      for (let frame = window; ; frame = frame.parent) {
        if (/^https?:/.test(frame.location.href)) return frame.location.href
        if (frame === frame.parent) return null
      }
    } catch (_) {
      return null
    }
  }

  const url = documentUrl()
  if (!url) return
  const mark = Symbol.for('__POV_MARK__')
  const page = JSON.parse(bridge.documentResources(url, window === window.top))
  if (!page.enabled) {
    // Also stops scriptlets already registered for this origin.
    if (!window[mark]) Object.defineProperty(window, mark, { value: true })
    return
  }

  const NativeObserver = window.MutationObserver
  const nativeSetTimeout = window.setTimeout.bind(window)

  if (page.skipCountdown) installCountdownSkipper()

  // Strict CSP pages reject eval; the per-origin registered copy covers them.
  if (page.script && !window[mark]) {
    try {
      ;(0, eval)(page.script)
    } catch (_) {}
  }

  // WebView can only answer a blocked request with an HTTP response, which a
  // no-cors fetch treats as success. Fail here so pages see a network error.
  const BLOCKED_HOST = 'blocked.invalid'
  const isBlocked = (target, type, method = 'GET') => {
    try {
      const { href } = new URL(target, document.baseURI)
      return /^(https?|wss?):/.test(href) && bridge.isBlocked(href, url, type, String(method).toUpperCase())
    } catch (_) {
      return false
    }
  }
  if (window.fetch) {
    window.fetch = new Proxy(window.fetch, {
      apply(target, thisArg, args) {
        const input = args[0]
        const request = input && typeof input === 'object' && 'url' in input ? input : null
        const method = args[1]?.method || request?.method
        return isBlocked(request ? request.url : input, 'xmlhttprequest', method)
          ? Promise.reject(new TypeError('Failed to fetch'))
          : Reflect.apply(target, thisArg, args)
      },
    })
  }
  const xhr = window.XMLHttpRequest.prototype
  xhr.open = new Proxy(xhr.open, {
    apply(target, thisArg, args) {
      if (isBlocked(args[1], 'xmlhttprequest', args[0])) args[1] = `https://${BLOCKED_HOST}/`
      return Reflect.apply(target, thisArg, args)
    },
  })

  const NativeWebSocket = window.WebSocket
  if (NativeWebSocket) {
    window.WebSocket = new Proxy(NativeWebSocket, {
      construct(target, args, newTarget) {
        return Reflect.construct(
          target,
          isBlocked(args[0], 'websocket') ? [`wss://${BLOCKED_HOST}/`] : args,
          newTarget === window.WebSocket ? target : newTarget,
        )
      },
    })
  }

  // ---- Element hiding ----

  const sheet = new CSSStyleSheet()
  sheet.replaceSync(page.css)
  const attachSheet = () => {
    if (!document.adoptedStyleSheets.includes(sheet)) {
      document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet]
    }
  }
  const addRule = (rule) => {
    try {
      sheet.insertRule(rule, sheet.cssRules.length)
    } catch (_) {}
  }
  attachSheet()

  const seenClasses = new Set()
  const seenIds = new Set()
  let newClasses = []
  let newIds = []

  const collect = (element) => {
    const id = element.id
    if (typeof id === 'string' && id && !seenIds.has(id)) {
      seenIds.add(id)
      newIds.push(id)
    }
    for (const name of element.classList) {
      if (!seenClasses.has(name)) {
        seenClasses.add(name)
        newClasses.push(name)
      }
    }
  }

  const hideGeneric = () => {
    if (page.generichide || (!newClasses.length && !newIds.length)) return
    const query = { classes: newClasses, ids: newIds, exceptions: page.exceptions }
    newClasses = []
    newIds = []
    for (const selector of JSON.parse(bridge.hiddenSelectors(JSON.stringify(query)))) {
      addRule(`${selector}{display:none!important}`)
    }
  }

  // ---- Procedural filters ----

  const styleAttributes = new Map()
  const styleAttribute = (style) => {
    let name = styleAttributes.get(style)
    if (!name) {
      name = 'a' + Math.random().toString(36).slice(2, 12)
      styleAttributes.set(style, name)
      addRule(`[${name}]{${style}}`)
    }
    return name
  }
  const actions = {
    'style': (element, style) => element.setAttribute(styleAttribute(style), ''),
    'remove': (element) => element.remove(),
    'remove-attr': (element, name) => element.removeAttribute(name),
    'remove-class': (element, name) => {
      if (element.classList.contains(name)) element.classList.remove(name)
    },
  }
  const procedural = []
  for (const { selector, action } of page.procedural) {
    try {
      procedural.push({ filter: compileProceduralSelector(selector), action })
    } catch (_) {}
  }
  const runProcedural = () => {
    for (const { filter, action } of procedural) {
      try {
        for (const element of applyCompiledSelector(filter)) {
          if (action) actions[action.type](element, action.arg)
          else actions.style(element, 'display:none!important')
        }
      } catch (_) {}
    }
  }

  // ---- $csp rules ----

  let policies = page.csp ? page.csp.split(',') : []
  const applyPolicies = () => {
    if (!policies.length || !document.head) return
    for (const policy of policies) {
      const meta = document.createElement('meta')
      meta.httpEquiv = 'Content-Security-Policy'
      meta.content = policy.trim()
      document.head.append(meta)
      meta.remove()
    }
    policies = []
  }

  // ---- Observation ----

  const THROTTLE_MS = 100
  let scheduled = false
  let waiting = []
  const flush = () => {
    scheduled = false
    const records = waiting
    waiting = []
    collectAll(records)
    attachSheet()
    hideGeneric()
    if (procedural.length && document.documentElement) runProcedural()
  }

  const collectAll = (records) => {
    if (page.generichide) return
    for (const { type, target, addedNodes } of records) {
      if (type === 'attributes') {
        collect(target)
        continue
      }
      for (const node of addedNodes) {
        // Busy pages remove much of what they add before the next batch.
        if (node.nodeType !== 1 || !node.isConnected) continue
        collect(node)
        if (node.firstElementChild) {
          for (const child of node.querySelectorAll('[id],[class]')) collect(child)
        }
      }
    }
  }

  const onMutations = (records) => {
    applyPolicies()
    // Leading edge hides ads before first paint; later batches are throttled.
    if (scheduled) {
      for (const record of records) waiting.push(record)
      return
    }
    scheduled = true
    collectAll(records)
    attachSheet()
    hideGeneric()
    nativeSetTimeout(flush, THROTTLE_MS)
  }

  if (document.documentElement) {
    applyPolicies()
    for (const element of document.querySelectorAll('[id],[class]')) collect(element)
    flush()
  }
  new NativeObserver(onMutations).observe(document, {
    subtree: true,
    childList: true,
    attributeFilter: ['id', 'class'],
  })
}

runContentScript()

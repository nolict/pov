// The parts of `chrome` and `browser` that extensions use most, on top of `pov`. Delete what yours does not need.
// Works with callbacks and with promises. Load it before any other script, once per page.
(() => {
  const { pov } = globalThis;
  const PAGES = `https://${pov.id}.pov-extension.invalid/`;
  const inPage = pov.script === 'content';
  const nothing = async () => {};

  const makeEvent = () => {
    const listeners = new Set();
    return {
      addListener: (listener) => void listeners.add(listener),
      removeListener: (listener) => void listeners.delete(listener),
      hasListener: (listener) => listeners.has(listener),
      hasListeners: () => listeners.size > 0,
      listeners,
      fire: (...args) => [...listeners].forEach((listener) => listener(...args)),
    };
  };

  /** Answers through the callback when there is one, as Chrome does. */
  const answering = (action) => (...args) => {
    const callback = typeof args.at(-1) === 'function' ? args.pop() : undefined;
    const result = Promise.resolve().then(() => action(...args));
    if (!callback) return result;
    result.then((value) => callback(value), (error) => {
      api.runtime.lastError = { message: error.message };
      try {
        callback();
      } finally {
        delete api.runtime.lastError;
      }
    });
    return undefined;
  };

  // ---- Storage ----

  const changed = makeEvent();
  const makeArea = (store, own) => {
    const names = async () => (await store.keys()).filter((key) => key.startsWith(own)).map((key) => key.slice(own.length));
    const load = async (wanted) => {
      const values = await Promise.all(wanted.map((name) => store.get(own + name)));
      return Object.fromEntries(wanted.map((name, index) => [name, values[index]]).filter(([, value]) => value !== null));
    };
    const remove = async (wanted) => {
      await Promise.all([wanted].flat().map((name) => store.remove(own + name)));
    };
    return {
      get: answering(async (wanted) => {
        if (wanted === undefined || wanted === null) return load(await names());
        if (typeof wanted === 'string' || Array.isArray(wanted)) return load([wanted].flat());
        return { ...wanted, ...(await load(Object.keys(wanted))) };
      }),
      set: answering(async (items) => {
        await Promise.all(Object.entries(items).filter(([, value]) => value !== undefined).map(([name, value]) => store.set(own + name, value)));
      }),
      remove: answering(remove),
      clear: answering(async () => remove(await names())),
      onChanged: makeEvent(),
    };
  };
  // An extension that insists on `storage.sync` gets: sync: makeArea(pov.storage, 'sync:'), which stays on this phone.
  const storage = { local: makeArea(pov.storage, 'local:'), session: makeArea(pov.session, 'session:'), onChanged: changed };
  pov.storage.onChange(async ({ key, session }) => {
    const [area, ...rest] = key.split(':');
    const target = storage[area]?.onChanged;
    if (!rest.length || !target || !changed.hasListeners() && !target.hasListeners()) return;
    const value = await (session ? pov.session : pov.storage).get(key);
    // Pov does not tell the old value, only `true` here for something that was removed.
    const changes = { [rest.join(':')]: value === null ? { oldValue: true } : { newValue: value } };
    changed.fire(changes, area);
    target.fire(changes, area);
  });

  // ---- Messages ----

  const received = makeEvent();
  const asTab = (tab) => tab && { ...tab, windowId: 1, active: true, status: 'complete' };

  /** The first answer counts. A listener that returns true or a promise answers later. */
  const deliver = (message, sender) => new Promise((resolve) => {
    const pending = [];
    let later = false;
    for (const listener of received.listeners) {
      try {
        const result = listener(message, sender, resolve);
        if (result === true) later = true;
        else if (typeof result?.then === 'function') pending.push(result.then((value) => { if (value !== undefined) resolve(value); }));
      } catch (error) {
        console.error(error);
      }
    }
    if (!later) Promise.allSettled(pending).then(() => resolve(undefined));
  });

  const addCss = async (text) => {
    const sheet = new CSSStyleSheet();
    sheet.replaceSync(text);
    document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
  };
  // Release files have no folders.
  const plain = (path) => path.split('/').at(-1);
  const inPageActions = {
    run: async (files) => { for (const file of files) await pov.files.run(plain(file)); },
    css: async ({ files = [], css }) => {
      if (css) await addCss(css);
      for (const file of files) await addCss(await pov.files.read(plain(file)));
    },
    capture: () => pov.capture.read(),
  };

  pov.message.onReceive(async ({ to, message, action, value }, from) => {
    if (to !== (inPage ? 'tab' : 'extension')) return undefined;
    try {
      if (action) return { value: await inPageActions[action](value) };
      const answer = await deliver(message, { id: pov.id, url: from.tab?.url, tab: asTab(from.tab), frameId: 0 });
      return received.hasListeners() ? { value: answer } : undefined;
    } catch (error) {
      return { error: error.message };
    }
  });
  const send = async (data, options) => {
    const answer = await pov.message.send(data, options);
    if (!answer) throw new Error('Could not establish connection. Receiving end does not exist.');
    if (answer.error) throw new Error(answer.error);
    return answer.value;
  };
  const inTab = async (tabId, action, value) => send({ to: 'tab', action, value }, { tabId: tabId ?? (await pov.tabs.active())?.id });

  // ---- The rest ----

  const open = (url, here) => (url.startsWith(PAGES) ? pov.panel.open(url.slice(PAGES.length)) : pov.tabs.open(url, { here }));
  const menuClicked = makeEvent();
  pov.menu.onClick(async ({ id, url, linkUrl, imageUrl }) => {
    if (inPage || !menuClicked.hasListeners()) return;
    menuClicked.fire({ menuItemId: id, pageUrl: url, linkUrl, srcUrl: imageUrl, mediaType: imageUrl && 'image' }, asTab(await pov.tabs.active()));
  });
  const alarmed = makeEvent();
  pov.timer.onFire(({ name }) => alarmed.fire({ name }));

  const api = {
    runtime: {
      id: pov.id,
      getURL: (path) => PAGES + path.replace(/^\//, ''),
      getManifest: () => ({ version: pov.version, manifest_version: 3 }),
      getPlatformInfo: answering(async () => ({ os: 'android' })),
      openOptionsPage: answering(() => pov.panel.open('settings.html')),
      sendMessage: answering((message) => send({ to: 'extension', message })),
      onMessage: received,
      onInstalled: makeEvent(),
      onStartup: makeEvent(),
    },
    storage,
    tabs: {
      query: answering(async () => [asTab(await pov.tabs.active())].filter(Boolean)),
      get: answering(async (tabId) => asTab(await pov.tabs.get(tabId))),
      create: answering(({ url }) => open(url, false)),
      update: answering((...args) => open(args.at(-1).url, true)),
      sendMessage: answering((tabId, message) => send({ to: 'tab', message }, { tabId })),
      captureVisibleTab: answering(() => inTab(undefined, 'capture')),
      onActivated: makeEvent(),
      onUpdated: makeEvent(),
      onRemoved: makeEvent(),
    },
    scripting: {
      executeScript: answering(async ({ target, files }) => {
        if (!files) throw new Error('Pov only runs files');
        await inTab(target.tabId, 'run', files);
        return [{ frameId: 0 }];
      }),
      insertCSS: answering(({ target, files, css }) => inTab(target.tabId, 'css', { files, css })),
    },
    alarms: {
      create: (name, { when, delayInMinutes, periodInMinutes }) => {
        const seconds = when ? (when - Date.now()) / 1000 : (delayInMinutes ?? periodInMinutes) * 60;
        return pov.timer.set(name, Math.max(seconds, 30), Boolean(periodInMinutes));
      },
      clear: answering((name) => pov.timer.clear(name)),
      onAlarm: alarmed,
    },
    contextMenus: { create: () => {}, removeAll: answering(nothing), onClicked: menuClicked },
    action: { setBadgeText: nothing, setBadgeBackgroundColor: nothing, setIcon: nothing, openPopup: () => pov.panel.open(), onClicked: makeEvent() },
    i18n: { getUILanguage: () => navigator.language, getMessage: () => '' },
  };
  globalThis.browser = api;
  if (globalThis.chrome) Object.assign(globalThis.chrome, api);
  else globalThis.chrome = api;

  if (inPage) {
    // Unlike in Chrome, a page's Trusted Types rule also binds this world. The page keeps its own prototypes.
    if (globalThis.trustedTypes) {
      try {
        const trusted = trustedTypes.createPolicy(`${pov.id}-${crypto.randomUUID()}`, { createHTML: (html) => html });
        const innerHTML = Object.getOwnPropertyDescriptor(Element.prototype, 'innerHTML');
        const { parseFromString } = DOMParser.prototype;
        Object.defineProperty(Element.prototype, 'innerHTML', {
          ...innerHTML,
          set(html) { innerHTML.set.call(this, trusted.createHTML(html ?? '')); },
        });
        DOMParser.prototype.parseFromString = function (text, type) { return parseFromString.call(this, trusted.createHTML(text), type); };
      } catch (error) {
        console.warn('Trusted Types policy refused', error);
      }
    }
    return;
  }

  // ---- What pages of an extension may do elsewhere ----

  window.close = () => pov.panel.close();
  if (navigator.clipboard) Object.defineProperty(navigator.clipboard, 'writeText', { value: (text) => pov.clipboard.write(String(text)) });

  const fetchHere = globalThis.fetch.bind(globalThis);
  globalThis.fetch = async (input, init = {}) => {
    const url = typeof input === 'string' ? input : input.url ?? String(input);
    const [, dataType, data] = /^data:([^;,]+)[^,]*;base64,(.*)$/s.exec(url) ?? [];
    if (data) return new Response(Uint8Array.from(atob(data), (char) => char.charCodeAt(0)), { headers: { 'Content-Type': dataType } });
    if (url.startsWith(PAGES) || !/^https?:/.test(url)) return url.startsWith('blob:') ? fetchHere(input, init) : new Response(await pov.files.read(plain(url)));
    const { status, text, type } = await pov.network.fetch(url, {
      method: init.method,
      headers: Object.fromEntries(new Headers(init.headers)),
      body: init.body ?? undefined,
    });
    return new Response([204, 205, 304].includes(status) ? null : text, { status, headers: { 'Content-Type': type } });
  };

  const blobs = new Map();
  const { createObjectURL, revokeObjectURL } = URL;
  URL.createObjectURL = (blob) => {
    const url = createObjectURL.call(URL, blob);
    blobs.set(url, blob);
    return url;
  };
  URL.revokeObjectURL = (url) => {
    blobs.delete(url);
    revokeObjectURL.call(URL, url);
  };
  const toBase64 = (blob) => new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result.slice(reader.result.indexOf(',') + 1));
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(blob);
  });
  const save = async (link) => {
    const blob = blobs.get(link.href) ?? await (await fetch(link.href)).blob();
    await pov.download.save({ name: link.download, base64: await toBase64(blob), type: blob.type });
  };
  const clickLink = HTMLAnchorElement.prototype.click;
  // A link that is not in the document sends its click nowhere.
  HTMLAnchorElement.prototype.click = function () {
    if (this.hasAttribute('download') && !this.isConnected) save(this).catch(console.error);
    else clickLink.call(this);
  };
  document.addEventListener('click', (event) => {
    const link = event.target.closest?.('a[download]');
    if (!link) return;
    event.preventDefault();
    save(link).catch(console.error);
  });
})();

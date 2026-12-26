// Makes the `pov` object of an extension. `port` leads to the browser, `script` is where this runs.
(port, script, info) => {
  const calls = new Map();
  const listeners = { menu: [], message: [], timer: [], page: [], storage: [] };
  let last = 0;

  const call = (api, args) => new Promise((resolve, reject) => {
    const text = JSON.stringify({ call: ++last, api, args });
    if (text.length > info.maxMessage) throw new RangeError('The message is too large');
    calls.set(last, { resolve, reject });
    port.postMessage(text);
  });
  const on = (name) => (listener) => {
    if (typeof listener !== 'function') throw new TypeError('A function is needed');
    listeners[name].push(listener);
  };
  const run = async (listener, data, from) => {
    try {
      return await listener(data, from);
    } catch (error) {
      console.error(`[${info.id}]`, error);
    }
  };

  port.onmessage = async (event) => {
    const message = JSON.parse(event.data);
    if (message.call) {
      const { resolve, reject } = calls.get(message.call);
      calls.delete(message.call);
      if (message.error === undefined) resolve(message.value);
      else reject(new Error(message.error));
      return;
    }
    const answers = await Promise.all(listeners[message.event].map((listener) => run(listener, message.data, message.from)));
    if (message.answer) {
      const text = JSON.stringify({ answer: message.answer, value: answers.find((answer) => answer !== undefined) });
      if (text.length > info.maxMessage) console.error(`[${info.id}] The answer is too large`);
      port.postMessage(text.length > info.maxMessage ? JSON.stringify({ answer: message.answer }) : text);
    }
  };

  // Once the script of the extension had its chance to listen.
  const ready = () => port.postMessage('{"ready":true}');
  if (document.readyState === 'loading') addEventListener('DOMContentLoaded', ready, { once: true });
  else setTimeout(ready, 0);

  const area = (session) => ({
    get: (key) => call('storage.get', { key, session }),
    set: (key, value) => call('storage.set', { key, value, session }),
    remove: (key) => call('storage.remove', { key, session }),
    keys: () => call('storage.keys', { session }),
  });

  const freeze = (object) => {
    for (const value of Object.values(object)) if (typeof value === 'object') freeze(value);
    return Object.freeze(object);
  };
  return freeze({
    id: info.id,
    version: info.version,
    apiVersion: info.apiVersion,
    script,
    menu: { onClick: on('menu') },
    panel: { open: (page) => call('panel.open', { page }), close: () => call('panel.close') },
    theme: { set: (theme) => call('theme.set', theme), reset: () => call('theme.reset') },
    storage: { ...area(false), onChange: on('storage') },
    session: area(true),
    capture: {
      read: () => call('capture.read'),
      screen: () => call('capture.screen'),
      page: () => call('capture.page'),
      area: ({ x, y, width, height }) => call('capture.area', { x, y, width, height }),
    },
    timer: {
      set: (name, seconds, repeat = false) => call('timer.set', { name, seconds, repeat }),
      clear: (name) => call('timer.clear', { name }),
      onFire: on('timer'),
    },
    message: { send: (data, { tabId } = {}) => call('message.send', { data, tabId }), onReceive: on('message') },
    page: { onLoaded: on('page') },
    files: { run: (name) => call('files.run', { name }), read: (name) => call('files.read', { name }) },
    tabs: {
      active: () => call('tabs.active'),
      get: (tabId) => call('tabs.get', { tabId }),
      open: (url, { here = false } = {}) => call('tabs.open', { url, here }),
    },
    network: { fetch: (url, { method, headers, body } = {}) => call('network.fetch', { url, method, headers, body }) },
    clipboard: { write: (text) => call('clipboard.write', { text }) },
    download: { save: ({ name, text, base64, type }) => call('download.save', { name, text, base64, type }) },
  });
}

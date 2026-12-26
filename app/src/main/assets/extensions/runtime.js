// Makes the `pov` object of an extension. `port` leads to the browser, `script` is where this runs.
(port, script, info) => {
  const calls = new Map();
  const listeners = { menu: [], message: [], timer: [], page: [] };
  let last = 0;

  const call = (api, args) => new Promise((resolve, reject) => {
    calls.set(++last, { resolve, reject });
    port.postMessage(JSON.stringify({ call: last, api, args }));
  });
  const on = (name) => (listener) => {
    if (typeof listener !== 'function') throw new TypeError('A function is needed');
    listeners[name].push(listener);
  };
  const run = async (listener, data) => {
    try {
      return await listener(data);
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
    const answers = await Promise.all(listeners[message.event].map((listener) => run(listener, message.data)));
    if (message.answer) {
      port.postMessage(JSON.stringify({ answer: message.answer, value: answers.find((answer) => answer !== undefined) }));
    }
  };

  // Once the script of the extension had its chance to listen.
  const ready = () => port.postMessage('{"ready":true}');
  if (document.readyState === 'loading') addEventListener('DOMContentLoaded', ready, { once: true });
  else setTimeout(ready, 0);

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
    panel: { open: () => call('panel.open'), close: () => call('panel.close') },
    theme: { set: (theme) => call('theme.set', theme), reset: () => call('theme.reset') },
    storage: {
      get: (key) => call('storage.get', { key }),
      set: (key, value) => call('storage.set', { key, value }),
      remove: (key) => call('storage.remove', { key }),
      keys: () => call('storage.keys'),
    },
    capture: {
      screen: () => call('capture.screen'),
      page: () => call('capture.page'),
      area: ({ x, y, width, height }) => call('capture.area', { x, y, width, height }),
    },
    timer: {
      set: (name, seconds, repeat = false) => call('timer.set', { name, seconds, repeat }),
      clear: (name) => call('timer.clear', { name }),
      onFire: on('timer'),
    },
    message: { send: (data) => call('message.send', { data }), onReceive: on('message') },
    page: { onLoaded: on('page') },
  });
}

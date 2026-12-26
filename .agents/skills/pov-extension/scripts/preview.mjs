// node preview.mjs <folder> [page.html] [port]: runs an extension in a desktop browser with an imitation of `pov`.
// For layout and logic. It has no isolated worlds, no pictures of the page, and `background` never stops by itself.
import { readFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { join } from 'node:path';

const [folder, pageFile, port = '8123'] = process.argv.slice(2);
if (!folder) {
  console.error('Usage: node preview.mjs <folder> [page.html] [port]');
  process.exit(2);
}
const read = (name) => readFileSync(join(folder, name));
const manifest = () => JSON.parse(read('manifest.json'));
const TYPES = { html: 'text/html', js: 'text/javascript', css: 'text/css', svg: 'image/svg+xml', png: 'image/png' };
const SAMPLE = '<!doctype html><meta name="viewport" content="width=device-width"><title>Sample page</title><h1>Sample page</h1><p>Some <a href="https://example.com/">text with a link</a>.</p>';

/** Runs in the browser, in each part of the extension. */
function makePov(script, manifest) {
  const hub = (top.povHub ??= { parts: {}, call: 0 });
  const listeners = { menu: [], message: [], timer: [], page: [], storage: [] };
  hub.parts[script] = { listeners, window };
  const copy = (value) => (value === undefined ? null : JSON.parse(JSON.stringify(value)));
  const living = () => Object.entries(hub.parts).filter(([, part]) => part.window === top || part.window.frameElement?.isConnected);
  const tell = (event, data, parts = ['content', 'panel', 'background']) => {
    for (const [name, part] of living()) if (parts.includes(name)) part.listeners[event].forEach((listener) => listener(copy(data)));
  };
  const on = (event) => (listener) => void listeners[event].push(listener);
  const needs = (permission, action) => async (...args) => {
    if (permission && !manifest.permissions?.includes(permission)) throw new Error(`Missing permission: ${permission}`);
    return copy(await action(...args));
  };
  const fromContent = () => { if (script !== 'content') throw new Error('Only for pages of the web'); };
  const tab = () => ({ id: 1, url: top.location.href, title: top.document.title });
  const area = (store, session) => {
    const own = `${manifest.id}:`;
    const change = (key, value) => {
      if (value === null) store.removeItem(own + key);
      else store.setItem(own + key, JSON.stringify(value));
      tell('storage', { key, session });
    };
    return {
      get: needs('storage', (key) => JSON.parse(store.getItem(own + key))),
      set: needs('storage', (key, value) => change(key, copy(value))),
      remove: needs('storage', (key) => change(key, null)),
      keys: needs('storage', () => Object.keys(store).filter((key) => key.startsWith(own)).map((key) => key.slice(own.length))),
    };
  };
  const frame = (id, src, style) => {
    top.document.getElementById(id)?.remove();
    const element = top.document.createElement('iframe');
    Object.assign(element, { id, src });
    element.style.cssText = style;
    top.document.documentElement.append(element);
  };
  const timers = (hub.timers ??= {});
  const noPicture = needs('capture', () => { throw new Error('The preview cannot take pictures'); });
  // Those of the page: it outlives the frames.
  hub.tell ??= tell;
  hub.openPanel ??= (page) => frame('pov-panel', `/extension/${page}`, 'position:fixed;inset:0;width:100%;height:calc(100% - 56px);border:0;background:Canvas;z-index:2147483646');
  hub.startBackground ??= () => frame('pov-background', '/extension/', 'display:none');

  return {
    id: manifest.id,
    version: manifest.version,
    apiVersion: 1,
    script,
    menu: { onClick: on('menu') },
    panel: {
      open: needs('panel', (page = manifest.panel) => hub.openPanel(page)),
      close: needs('panel', () => top.document.getElementById('pov-panel')?.remove()),
    },
    theme: { set: needs('theme', (theme) => console.log('theme', theme)), reset: needs('theme', () => console.log('theme reset')) },
    storage: { ...area(localStorage, false), onChange: on('storage') },
    session: area(sessionStorage, true),
    capture: { read: noPicture, screen: noPicture, page: noPicture, area: noPicture },
    timer: {
      set: needs('background', (name, seconds, repeat = false) => {
        if (!(seconds >= 30 && seconds <= 604800)) throw new Error('A timer needs 30 to 604800 seconds');
        clearInterval(timers[name]);
        timers[name] = (repeat ? top.setInterval : top.setTimeout)(() => tell('timer', { name }, ['background']), seconds * 1000);
      }),
      clear: needs('background', (name) => clearInterval(timers[name])),
      onFire: on('timer'),
    },
    message: {
      send: needs(null, async (data) => {
        const from = { script, ...(script === 'content' && { tab: tab() }) };
        const others = living().filter(([name]) => name !== script).flatMap(([, part]) => part.listeners.message);
        const answers = await Promise.all(others.map((listener) => Promise.resolve().then(() => listener(copy(data), from)).catch((error) => void console.error(error))));
        return answers.find((answer) => answer !== undefined && answer !== null);
      }),
      onReceive: on('message'),
    },
    page: { onLoaded: on('page') },
    files: {
      run: needs(null, async (name) => {
        fromContent();
        const code = await (await top.fetch(`/extension/${name}`)).text();
        (0, eval)(code);
      }),
      read: needs(null, async (name) => (await top.fetch(`/extension/${name}`)).text()),
    },
    tabs: {
      active: needs('tabs', tab),
      get: needs('tabs', (id) => (id === 1 ? tab() : null)),
      open: needs('tabs', (url) => { console.log('open', url); top.open(url); }),
    },
    network: {
      fetch: needs('network', async (url, options = {}) => {
        const answer = await (await top.fetch('/network', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ url, ...options }) })).json();
        if (answer.error) throw new Error(answer.error);
        return answer;
      }),
    },
    clipboard: { write: needs('clipboard', (text) => { console.log('clipboard', text); hub.clipboard = text; }) },
    download: {
      save: needs(null, ({ name, text, base64, type }) => {
        const link = top.document.createElement('a');
        link.href = base64 === undefined ? `data:${type || 'text/plain'},${encodeURIComponent(text)}` : `data:${type};base64,${base64}`;
        link.download = name;
        link.click();
      }),
    },
  };
}

/** Runs in the page after the content script: the menu, and what wakes the background. */
function startPreview(manifest) {
  const hub = top.povHub;
  const click = (item) => {
    if (item.panel) hub.openPanel(manifest.panel);
    hub.tell('menu', { id: item.id, url: location.href }, ['content', 'background']);
  };
  const bar = document.createElement('div');
  bar.id = 'pov-menu';
  bar.style.cssText = 'all:initial;position:fixed;bottom:0;left:0;right:0;height:56px;display:flex;gap:8px;align-items:center;padding:0 8px;background:#222;z-index:2147483647';
  const add = (title, action) => {
    const button = document.createElement('button');
    button.textContent = title;
    button.style.cssText = 'min-height:40px;padding:0 12px';
    button.onclick = action;
    bar.append(button);
  };
  for (const item of manifest.menu ?? []) if (!item.places?.length || item.places.includes('page')) add(item.title, () => click(item));
  if (manifest.settings) add('Settings', () => hub.openPanel(manifest.settings));
  add('Close panel', () => document.getElementById('pov-panel')?.remove());
  document.documentElement.append(bar);
  if (!manifest.background) return;
  hub.startBackground();
  document.getElementById('pov-background').onload = () => {
    if (manifest.background.pageLoaded) hub.tell('page', { url: location.href, title: document.title, active: true }, ['background']);
  };
}

const inline = (code) => code.replaceAll('</script', '<\\/script');
const pov = (script) => `<script>globalThis.pov = (${inline(makePov.toString())})('${script}', ${inline(JSON.stringify(manifest()))});</script>`;
const policy = (network) => "default-src 'none'; script-src 'self' 'unsafe-inline' 'wasm-unsafe-eval'; style-src 'self' 'unsafe-inline'; form-action 'none'; base-uri 'none'; "
  + (network ? "img-src 'self' data: blob: https:; media-src data: blob: https:; font-src data: https:; frame-src https:" : "img-src 'self' data: blob:; media-src data: blob:; font-src data:");

const testPage = () => {
  const { content } = manifest();
  const style = content?.css ? `<style>${read(content.css)}</style>` : '';
  const script = content?.js ? inline(read(content.js).toString()) : '';
  return `${pageFile ? readFileSync(pageFile, 'utf8') : SAMPLE}${style}${pov('content')}<script>(() => {\n${script}\n})();</script><script>(${inline(startPreview.toString())})(${inline(JSON.stringify(manifest()))});</script>`;
};

const extensionFile = (name) => {
  const { background, permissions = [], icon, content, panel, settings, files = [] } = manifest();
  const headers = { 'Content-Security-Policy': policy(permissions.includes('network')) };
  if (!name) return [headers, 'html', `<!doctype html>${pov('background')}<script src="/extension/${background.js}"></script>`];
  if (![icon, content?.js, content?.css, panel, settings, background?.js, ...files].includes(name)) return null;
  const type = name.split('.').at(-1);
  return [headers, type, type === 'html' ? `<!doctype html>${pov('panel')}${read(name)}` : read(name)];
};

const network = async (request) => {
  let body = '';
  for await (const chunk of request) body += chunk;
  const { url, method, headers, body: data } = JSON.parse(body);
  if (!url.startsWith('https://')) return { error: 'Only https' };
  try {
    const answer = await fetch(url, { method, headers, body: data });
    return { ok: answer.ok, status: answer.status, url: answer.url, type: answer.headers.get('content-type') ?? '', text: await answer.text() };
  } catch (error) {
    return { error: error.cause?.message ?? error.message };
  }
};

const own = `http://localhost:${port}`;
createServer(async (request, response) => {
  const send = (status, type, body, headers = {}) => response.writeHead(status, { 'Content-Type': `${type}${type === 'image/png' ? '' : '; charset=utf-8'}`, 'Cache-Control': 'no-store', ...headers }).end(body);
  try {
    const { pathname } = new URL(request.url, own);
    if (pathname === '/network') {
      // Only the preview itself may use this way into the network.
      if (request.headers.origin !== own || request.method !== 'POST') return send(403, 'text/plain', 'Refused');
      return send(200, 'application/json', JSON.stringify(await network(request)));
    }
    if (pathname.startsWith('/extension/')) {
      const file = extensionFile(pathname.slice('/extension/'.length));
      return file ? send(200, TYPES[file[1]], file[2], file[0]) : send(404, 'text/plain', 'Not in the manifest');
    }
    return pathname === '/' ? send(200, 'text/html', testPage()) : send(404, 'text/plain', 'Not found');
  } catch (error) {
    return send(500, 'text/plain', error.stack);
  }
}).listen(Number(port), '127.0.0.1', () => console.log(`${own}/`));

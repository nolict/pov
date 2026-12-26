// node cdp.mjs                               lists the open pages of a debug build of Pov
// node cdp.mjs <part of url> <js> [id]       runs js in a page, or in the world of extension `id` in that page
import { execFileSync } from 'node:child_process';

const app = process.env.POV_PACKAGE ?? 'com.pov.browser.ext';
const [part, expression, id] = process.argv.slice(2);
const adb = (...args) => execFileSync('adb', args, { encoding: 'utf8' }).trim();
const port = adb('forward', 'tcp:0', `localabstract:webview_devtools_remote_${adb('shell', 'pidof', app)}`);
const leave = (text, code = 0) => {
  console.log(text);
  adb('forward', '--remove', `tcp:${port}`);
  process.exit(code);
};

const pages = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
const urls = pages.map((page) => page.url).join('\n');
if (!part) leave(urls);
const page = pages.find(({ url }) => url.includes(part));
if (!page) leave(`No page with ${part}. Open:\n${urls}`, 1);

const socket = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((resolve) => { socket.onopen = resolve; });
const waiting = new Map();
let last = 0;
const call = (method, params = {}) => new Promise((resolve) => {
  waiting.set(++last, resolve);
  socket.send(JSON.stringify({ id: last, method, params }));
});
const run = async (contextId) => {
  const { result, error } = await call('Runtime.evaluate', { expression, contextId, awaitPromise: true, returnByValue: true, userGesture: true });
  if (error) leave(error.message, 1);
  if (result.exceptionDetails) leave(result.exceptionDetails.exception?.description ?? result.exceptionDetails.text, 1);
  leave(typeof result.result.value === 'string' ? result.result.value : JSON.stringify(result.result.value));
};
socket.onmessage = async ({ data }) => {
  const message = JSON.parse(data);
  waiting.get(message.id)?.(message);
  if (!id || message.method !== 'Runtime.executionContextCreated') return;
  // The worlds have no names; each extension knows its own id.
  const contextId = message.params.context.id;
  const { result } = await call('Runtime.evaluate', { expression: 'globalThis.pov?.id', contextId, returnByValue: true });
  if (result?.result.value === id) run(contextId);
};
setTimeout(() => leave(id ? `No answer from ${id}` : 'No answer', 1), 15_000);
if (id) call('Runtime.enable');
else run();

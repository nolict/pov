---
name: pov-extension
description: Create, port, test or release an extension for Pov Browser (Android), using its manifest.json format and `pov` API. Use when asked for a Pov extension, add-on or plugin, when porting a Chrome or Firefox extension to Pov, or when working in a `pov-*` extension repository. Does not need the source code of Pov.
---

# Pov extensions

Pov Browser is an Android browser on Chromium WebView. Its extensions use a format of their own: a `manifest.json`, plain web files, and a global object `pov`. They are **not** WebExtensions: `chrome.*` and `browser.*` do not exist. Users install one by typing `owner/repo`; Pov downloads the files of the latest GitHub release.

Everything needed is in this folder:

| File | Read it |
|---|---|
| [REFERENCE.md](REFERENCE.md) | Always, in full, before writing code: manifest, API, limits, lifetimes |
| [PORTING.md](PORTING.md) | When starting from a Chrome or Firefox extension |
| [TESTING.md](TESTING.md) | Before step 4 |

`API_VERSION` described here is 1. If the source of Pov is at hand and disagrees, the source is right: `app/src/main/java/com/pov/browser/extensions/` and `app/src/main/assets/extensions/runtime.js`.

## Steps

1. **Scope.** Map every feature to a `pov` function and to the part it runs in. Done when each feature has both, or is listed as not possible. If a core feature is not possible, tell the user before building.

   | The feature | Part |
   |---|---|
   | Reads or changes a web page | `content` |
   | Has a screen of its own | `panel`, `settings` |
   | Must happen without a page or panel open, or on a timer | `background` |
   | Only changes colors of the browser | `theme`, no code at all |

2. **Create a repository** for the extension alone, named `pov-<name>`, with `git init -b main`. Without a bundler the release files lie in its root. With one they go to `dist/`, which is in `.gitignore`.

3. **Write it**, starting from the smallest version that runs:

   ```json
   {
     "apiVersion": 1,
     "id": "hello",
     "name": "Hello",
     "version": "1.0.0",
     "matches": ["*://*/*"],
     "permissions": ["menu"],
     "content": { "js": "main.js" },
     "menu": [{ "id": "hello", "title": "Hello" }]
   }
   ```

   ```js
   pov.menu.onClick(({ id }) => {
     if (id === 'hello') alert(document.title);
   });
   ```

   Done when `node <this skill>/scripts/check.mjs <folder>` passes, and `matches` and `permissions` hold nothing the extension can do without.

4. **Test** as described in TESTING.md. Done when every feature of step 1 was seen working, and the report says where: preview, phone, or not at all.

5. **Write a README**: install, use, build, limits.

6. **Hand over.** Say what was tested and what was not. Committing, pushing, creating the GitHub repository and publishing the release each need the user's permission. Publishing is described in REFERENCE.md.

## Patterns

**Panel with saved data.** `permissions`: `menu`, `panel`, `storage`. The menu item opens the panel by itself.

```json
"panel": "panel.html",
"files": ["panel.js"],
"menu": [{ "id": "open", "title": "Notes", "panel": true }]
```

```html
<!doctype html>
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>
  :root { color-scheme: light dark; }
  body { margin: 0; padding: 16px; font: 16px system-ui; }
  textarea { box-sizing: border-box; width: 100%; height: 60vh; font: inherit; }
</style>
<textarea id="note" aria-label="Note"></textarea>
<script src="panel.js"></script>
```

```js
const note = document.querySelector('#note');
pov.storage.get('note').then((text) => { note.value = text ?? ''; });
note.addEventListener('input', () => pov.storage.set('note', note.value));
```

**Panel that works on the open page.** The panel asks, `content` answers.

```js
// panel.js
const links = await pov.message.send({ type: 'links' });   // in <script type="module">
if (!links) show('This page cannot be read.');
```

```js
// main.js
pov.message.onReceive(({ type }) => {
  if (type === 'links') return [...document.links].map((link) => link.href);
});
```

**Buttons over a page.** A closed shadow root keeps the styles of the page out, and a constructed style sheet passes its content policy.

```js
const host = document.createElement('div');
host.style.setProperty('all', 'initial', 'important');
const root = host.attachShadow({ mode: 'closed' });
const sheet = new CSSStyleSheet();
sheet.replaceSync('button { position: fixed; bottom: 96px; right: 16px; z-index: 2147483647; min-height: 48px; }');
root.adoptedStyleSheets = [sheet];
const button = document.createElement('button');
button.textContent = 'Done';
root.append(button);
document.documentElement.append(host);
```

**Work on a schedule.** `permissions`: `background`, `storage`, `network`.

```js
// background.js
pov.timer.onFire(async ({ name }) => {
  if (name !== 'refresh') return;
  const { ok, text } = await pov.network.fetch('https://example.com/feed.json');
  if (ok) await pov.storage.set('feed', JSON.parse(text));
});
```

The timer is set once from the panel or `content` with `pov.timer.set('refresh', 3600, true)`.

## Traps

- **`innerHTML` and `DOMParser` throw** in `content` on pages with Trusted Types, such as YouTube. Build elements with `createElement` and `textContent`.
- **Every matching page runs `content`.** Keep it small. Put large code in `files` and load it with `pov.files.run` once it is needed.
- **`content` runs once per page load.** Sites that change their address without loading a page need a `MutationObserver` or the `navigation` events.
- **`background` stops after 30 idle seconds**, and its variables are gone. Keep data in `pov.storage` and secrets in `pov.session`.
- **A panel covers the page** and closes when the user changes tabs. Call `pov.panel.close()` before the user has to touch the page.
- **A page has no `fetch` of its own.** Panels and `background` cannot fetch anything, not even their own files or `data:`; use `pov.network.fetch` and `pov.files.read`.
- **Nobody listening is not an error**: `pov.message.send` gives `null`.
- **Touch, not mouse.** There is no hover and no keyboard shortcut. Android sends neither `mouseup` nor `touchend` after text was selected; wait for `selectionchange` to settle. Make targets at least 48 px high.
- **Both themes.** Panels follow the system through `color-scheme` and `prefers-color-scheme`.

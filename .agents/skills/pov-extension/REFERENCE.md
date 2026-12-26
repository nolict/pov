# Reference

API version 1. Contents: [release](#release), [manifest](#manifestjson), [parts](#parts), [permissions](#permissions), [API](#the-pov-object).

## Release

Pov reads `https://github.com/<owner>/<repo>/releases/latest/download/<file>`. So the repository must be public, and the files must be **assets of the release**, not only in the repository. Drafts and pre-releases are not seen.

```bash
gh release create 1.0.0 manifest.json main.js icon.png
```

- No folders: every file is a plain name of `A-Z a-z 0-9 . _ -`. At most 2 MB per file, 64 KB for `manifest.json`.
- Every file the manifest names must be an asset; one missing file stops the installation.
- The version that counts is `version` in the manifest, not the tag. Raise it with each release. Pov looks for updates once a day and the user installs them.
- An update that asks for more permissions or more sites is shown to the user for approval again.
- `id` stays the same forever: it names the stored data. An `id` that is already installed from another repository is refused.
- Extensions are installed per browser profile. They do not run in incognito tabs or in installed web apps.

## manifest.json

```json
{
  "apiVersion": 1,
  "id": "my-extension",
  "name": "My extension",
  "version": "1.0.0",
  "description": "What it does.",
  "icon": "icon.png",
  "matches": ["https://*.example.com/*"],
  "permissions": ["menu", "panel", "storage", "background", "theme", "capture", "tabs", "network", "clipboard"],
  "content": { "js": "main.js", "css": "page.css" },
  "panel": "panel.html",
  "settings": "settings.html",
  "background": { "js": "background.js", "pageLoaded": true },
  "files": ["panel.js", "panel.css", "large.js"],
  "menu": [{ "id": "go", "title": "Go", "places": ["page", "link", "image"], "panel": false }],
  "theme": { "dark": { "primary": "#ffb000", "background": "#102030", "surface": "#1c3148", "text": "#f0f4f8" } }
}
```

| Key | Rule |
|---|---|
| `apiVersion` | Required. `1` |
| `id` | Required. 2 to 50 of `a-z 0-9 -`, no `-` at either end |
| `name` | Required. Cut after 60 characters |
| `version` | Required. One to four numbers with dots: `1.4.0` |
| `description` | Cut after 300 characters |
| `icon` | `.png`, square, best 192 x 192, shown in its own colors. Without it a puzzle piece is shown |
| `matches` | Up to 50. Required with `content` |
| `permissions` | See [below](#permissions). Unknown names are refused |
| `content` | `js`, `css` or both |
| `panel` | `.html`. Needs `panel` in `permissions` |
| `settings` | `.html`. Opened with the Settings button in the list of extensions |
| `background` | `js`; `pageLoaded: true` wakes it for each matching page. Needs `background` |
| `files` | Up to 20 more files: `.js .css .html .svg .png`. Files named elsewhere in the manifest are not repeated |
| `menu` | Up to 8. `id` differs for each. `title` is cut after 40 characters; about 10 fit on a tile. Needs `menu` |
| `theme` | `light`, `dark` or both, each with all four colors as `#rrggbb`. `text` needs a contrast of 4.5 on `background` and on `surface`. Needs `theme` |

**Matches** are `scheme://host/path`: scheme `http`, `https` or `*` for both; host `*` for every site, `example.com`, or `*.example.com`, which includes `example.com`; an optional `:port`; `*` in the path is any text. At most 6 `*` and 200 characters. `*://*/*` is every page. The part after `#` is ignored.

**Menu places**: `page` (default) is a tile in the main menu; `link` and `image` are in the menu that opens on a long press. With `"panel": true` the item opens `panel` directly.

## Parts

| | `content` | `panel`, `settings`, other `.html` | `background` |
|---|---|---|---|
| Runs in | The top frame of matching pages, after the DOM is ready. Not in iframes | Nearly the whole screen, with a title bar of Pov | A page nobody sees |
| Lives | Until the page is left | While open. One panel at a time | From an event until 30 idle seconds later |
| Sees | The DOM of the page, but not its JavaScript variables, nor they its own | Its own document | Its own document |
| Network | As the page: its cookies, its content policy, its CORS | None. With `network`: pictures, media, fonts and frames over https, and `pov.network.fetch` | As the panel |

- `content.js` runs inside a function: no `import`, no `await` at the top level. `content.css` is added to the page as a constructed style sheet.
- Pages load their files by plain name: `<script src="panel.js">`, `<script type="module" src="panel.js">`, `<link rel="stylesheet" href="panel.css">`. Inline scripts and styles work too. `pov` exists before the first script.
- `background.js` is a classic script: bundle its imports.
- The address of a page is `https://<id>.pov-extension.invalid/<file>`. It is a secure context, so `crypto.subtle` and Web Locks work.
- The content policy is `default-src 'none'` with own and inline scripts and styles, `data:` and `blob:` pictures and media, and `data:` fonts. `eval` and scripts of other servers never run. WebAssembly runs, but a `.wasm` file cannot be shipped: put it into a `.js` file as base64.
- A tap on a link in a panel opens a new tab when the extension has `tabs`, and does nothing otherwise.
- `<input type="file">` works in panels. `window.close()`, `<a download>` and `navigator.clipboard` do not; use `pov`.
- Registering listeners belongs at the top of the script. Events that wake `background` wait until it has run once.

## Permissions

The user sees these before installing.

| Name | Shown as |
|---|---|
| `menu` | Add buttons to the menus |
| `panel` | Show a panel of its own |
| `theme` | Change the colors of Pov |
| `storage` | Keep data on this phone |
| `capture` | Take pictures of the open page |
| `background` | Work in the background while Pov is open |
| `tabs` | See the open tabs and open links, also in other apps |
| `network` | Send and receive data from any server |
| `clipboard` | Put text in the clipboard |

A call without its permission fails with `Missing permission: <name>`.

## The `pov` object

Frozen, and the same in every part. All functions return a Promise, except the `on...` ones, which register a listener. A listener that throws is reported in the console. Data is JSON: no `Date`, `Map`, `Blob` or `undefined`. One call or answer holds at most 8 million characters.

### Always available

| | |
|---|---|
| `pov.id`, `pov.version`, `pov.apiVersion` | From the manifest |
| `pov.script` | `'content'`, `'panel'` (every page) or `'background'` |

### Messages between the parts

`pov.message.send(data, { tabId })` reaches all other parts: `background`, which it wakes, the open panel, and `content`. From `content` it reaches only the first two. `tabId` chooses the tab for `content`; the default is the active one. It gives the first answer that is neither `null` nor `undefined`, or `null` when there is none, after 30 seconds at the latest.

`pov.message.onReceive((data, from) => answer)`: the answer may be a Promise. `from.script` is the part that sent it, `from.tab` its `{ id, url, title }` when it was `content`. Return nothing for messages that are meant for another part.

### Menu: `menu`

`pov.menu.onClick(({ id, url, linkUrl, imageUrl }) => ...)` in `content` of the active tab and in `background`. `linkUrl` and `imageUrl` are only there for those places. In `content` it only works where `matches` fits.

### Panel: `panel`

- `pov.panel.open(page)`: `page` is an `.html` of the extension, with `?query` or `#hash` if needed. Without it the `panel` of the manifest opens. Replaces the open panel. `content` may only do this in the active tab.
- `pov.panel.close()`: closes the own panel, else nothing.

### Storage: `storage`

- `pov.storage.get(key)` (`null` when missing), `set(key, value)`, `remove(key)`, `keys()`. Kept until the extension is removed, up to 5 MB, per profile. Not encrypted.
- `pov.session`: the same four, in memory only, up to 1 MB. Gone when Pov closes or the extension is turned off or updated. For secrets.
- `pov.storage.onChange(({ key, session }) => ...)`: in all living parts, also in the one that made the change. It does not carry the value.

Two parts that read, change and write the same key can overwrite each other. Use a key per item, or a Web Lock (`navigator.locks`) between panel and `background`.

### Loading own files

- `pov.files.run(name)`: runs a `.js` from `files` beside the content script, only from `content`. It has the same `pov` and global scope. It resolves once the script ran.
- `pov.files.read(name)`: the text of any file in the manifest.

### Tabs: `tabs`

- `pov.tabs.active()`, `pov.tabs.get(tabId)`: `{ id, url, title }` or `null`. There is no list of all tabs.
- `pov.tabs.open(url, { here })`: a new tab, or the active one with `here: true`. Closes the panel. Addresses of other apps (`obsidian://`, `mailto:`) follow the user's settings for them: an app that is not yet allowed is asked about first.

### Network: `network`

`pov.network.fetch(url, { method, headers, body })` gives `{ ok, status, url, type, text }`. `body` and the answer are text, at most 4 MB. No CORS and no cookies. Only https in published builds of Pov. It waits 15 seconds for a connection and 120 for an answer. In `content`, the ordinary `fetch` acts as the page instead.

### Capture: `capture`, only from `content` in the active tab

- `pov.capture.read()`: the visible part of the page as a `data:image/jpeg;base64,` address, for the extension itself, for example to read a QR code.
- `pov.capture.screen()`, `page()`, `area({ x, y, width, height })`: a PNG that Pov shows the **user** to save or share. `area` is in CSS pixels from the top left of the whole page. Gives `{ width, height, truncated }`, never the picture. Hide own elements first.

### Timers: `background`

- `pov.timer.set(name, seconds, repeat = false)`: 30 seconds to 7 days, at most 10. The same name replaces the old one.
- `pov.timer.clear(name)`
- `pov.timer.onFire(({ name }) => ...)`, only in `background`.

Timers run only while Pov is running. One that was missed fires when Pov starts.

### Page events: `background` with `"pageLoaded": true`

`pov.page.onLoaded(({ url, title, active }) => ...)` for matching pages, in all tabs.

### Theme: `theme`

`pov.theme.set({ light, dark })`, with colors as in the manifest, and `pov.theme.reset()`. Lasts until it is changed or the extension is turned off. The last extension to set one wins.

### Clipboard and downloads

- `pov.clipboard.write(text)`: `clipboard`. Fails for texts of about 1 MB and more. There is no reading.
- `pov.download.save({ name, text, type })` or `{ name, base64, type }`: no permission; the user confirms each file. Fails while another file waits for an answer.

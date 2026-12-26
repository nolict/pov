# Porting a Chrome or Firefox extension

**Use the original code unchanged** and write only a bridge from `chrome.*` / `browser.*` to `pov`. Logic that is written again behaves differently from the original and has to be repaired with each of its updates.

## Before starting

1. Read the license. If it does not allow redistribution, stop and ask the user.
2. List what it uses of the browser, and look each one up below:
   ```bash
   grep -rnohE "(chrome|browser)\??\.[a-zA-Z]+\??\.[a-zA-Z]+" src | sort | uniq -c | sort -rn
   ```
3. Look for its path for phones, often under "Firefox for Android" or "mobile". What a phone cannot do is usually handled there already. The bridge answers `getPlatformInfo` with `{ os: 'android' }`.
4. Check `host_permissions`, `webRequest` and `declarativeNetRequest`. An ad blocker or a header changer cannot be ported.

## Layout

```text
upstream/          git submodule, pinned to a release, never edited
src/bridge.js      from templates/bridge.js, without what is not used
src/page.js        only when the content script is large: loads it on demand
build.mjs          uses the bundler in upstream/node_modules
manifest.json      the version of the original
LICENSE.upstream   its license, and those of fonts and other material
dist/              all release files, flat, in .gitignore
```

Install with the lock file and `--ignore-scripts`. When a line of the original must change, let `build.mjs` replace its text, and fail unless it occurs exactly once: then an update cannot silently lose the change.

What the build has to do:

- Bundle every entry into one file. `background` and content scripts: `iife`. Pages: `iife` or `es`. No code splitting, no `eval` source maps.
- Rewrite paths, so that nothing lies in a folder.
- Put fonts into the CSS and `.wasm` into the JavaScript as `data:` addresses.
- Load the bridge first: a `<script src="bridge.js">` at the start of `<head>` in each page, in front of the code in `background.js`, and as or in front of `main.js`. One instance per page, or listeners miss messages.
- With `webextension-polyfill`: resolve that import to `module.exports = globalThis.browser`.
- Run `check.mjs` on `dist/`.

## What becomes what

| Original | Pov |
|---|---|
| `action.default_popup` | `panel`, and a `menu` item with `"panel": true` |
| `options_page`, `options_ui` | `settings` |
| `content_scripts` | One `content.js`; more through `pov.files.run` |
| `scripting.executeScript({ files })` | A message to `content`, which calls `pov.files.run`. `func` is not possible: put it into a file |
| `scripting.insertCSS` | A message to `content`, which reads the file and adds a `CSSStyleSheet` |
| `storage.local`, `storage.session` | `pov.storage`, `pov.session` |
| `storage.sync` | Nothing syncs. Leave it out if the original copes without it, else keep it on the phone |
| `storage.onChanged` | `pov.storage.onChange`; read the value again. The old value is not known |
| `runtime.sendMessage`, `tabs.sendMessage` | `pov.message.send`, marked with where it is going |
| `runtime.connect` | Not there. Send single messages |
| `tabs.query({ active: true })` | `pov.tabs.active()`. There is no list of tabs |
| `tabs.captureVisibleTab` | A message to `content`, which calls `pov.capture.read()` |
| `tabs.onUpdated` | `background.pageLoaded` and `pov.page.onLoaded` |
| `alarms` | `pov.timer`, at least 30 seconds |
| `contextMenus` | `menu` in the manifest, with `places`. It cannot change while running |
| `downloads.download`, `<a download>` | `pov.download.save` |
| `fetch` to other servers | `pov.network.fetch`: text only, no cookies |
| `fetch('data:...')`, for WebAssembly | A `Response` made by the bridge |
| `navigator.clipboard.writeText` | `pov.clipboard.write` |
| `identity`, `commands`, `sidePanel`, `offscreen`, `notifications`, `cookies`, `history`, `bookmarks` | Not there. Ask the user when a core feature needs one |

## Traps

- Callbacks need `chrome.runtime.lastError` while they run. The template sets it.
- A listener that returns `true` answers later. The template waits for it.
- `pov.message.send` reaches all parts, so without a mark a message for the page is also handled by `background`.
- Pages of an extension have the scheme `https:`. Search the code for `chrome-extension:` and `moz-extension:`; such checks fail, for example one before `window.close()`.
- The panel covers the page. When the original closes its popup before the user picks something on the page, make sure that `pov.panel.close()` really happens.
- Secrets the original keeps in `storage.session` must go to `pov.session`. `pov.storage` is on the disk.
- Trusted Types: the template wraps `innerHTML` and `parseFromString` in the world of the extension with a policy under a random name. A policy named `default` would switch the protection off for the page itself.
- A build that depends on the store's `key`, on `externally_connectable` or on a login of the browser account has no counterpart.

## Prove that it is the same

When the original has a command line, an API for Node or tests with fixtures, run them on the page the phone saw and compare the two outputs. Explain every difference.

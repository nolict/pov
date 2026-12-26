# Testing

Three levels. Use the first always, and the best of the other two that is possible. Say in the report which ones were used.

| Level | Needs | Proves |
|---|---|---|
| [Preview](#1-preview) | Node 22 or newer, a desktop browser | Layout, logic, messages, storage |
| [Published release](#2-published-release) | A phone with Pov, permission to publish | Installing, permissions, everything the user sees |
| [Debug build](#3-debug-build) | The source of Pov, Android SDK, a phone with USB debugging | The same as the user sees, with a console and scripts |

`S` below is the `scripts` folder of this skill.

## 1. Preview

```bash
node $S/check.mjs <folder>
node $S/preview.mjs <folder> [page.html] [port]
```

Open the printed address at the size of a phone, about 390 x 840. The page is a sample or your own `page.html`, with `content` already running in it. The buttons at the bottom are the menu; panels open above them. It reads the files again with each reload, and works with Playwright or any other browser automation: panels are in `#pov-panel`, the menu in `#pov-menu`.

It is an imitation. `content` shares its variables with the page, `background` never stops, `pov.capture` fails, and there is no Trusted Types rule. What depends on these needs a phone.

## 2. Published release

After the user agreed to publish: create the release as in REFERENCE.md, preferably in a repository for tests. Not as a pre-release, which Pov does not see. On the phone: menu, **Extensions**, type `owner/repo`.

To try a change, raise `version`, publish again, and enter the same `owner/repo` once more.

There is no console here. Show errors in the panel while testing:

```js
addEventListener('error', ({ message }) => document.body.append(message));
addEventListener('unhandledrejection', ({ reason }) => document.body.append(String(reason)));
```

The user can do the tapping: give them a numbered list of what to do and what they should see.

## 3. Debug build

Get the source from the user or from `https://github.com/nolict/pov`, and build it as its README says. `ext.init.gradle` makes a second app, `com.pov.browser.ext`, so the user's own Pov and its data stay as they are. Never install a test build over `com.pov.browser`.

```bash
export ANDROID_SERIAL=<serial from adb devices>
./gradlew -I $S/ext.init.gradle :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.pov.browser.ext/com.pov.browser.MainActivity   # once, before the first push
```

Install an extension without a release, then drive it. `push.sh` checks the folder, copies it into the first profile and stops the app, which reads it again when it starts:

```bash
$S/push.sh <folder>
adb shell am start -n com.pov.browser.ext/com.pov.browser.MainActivity -a android.intent.action.VIEW -d https://example.com
node $S/cdp.mjs                                          # the open pages
node $S/cdp.mjs example.com 'document.title'             # as the page
node $S/cdp.mjs example.com 'pov.panel.open()' hello     # as extension `hello` in the page
node $S/cdp.mjs hello.pov-extension.invalid/panel.html 'document.body.innerText'
adb exec-out screencap -p > screen.png
adb logcat -d | grep -E 'FATAL|CONSOLE'
```

- `background` has the address `https://<id>.pov-extension.invalid/` without a file name. Name the file to reach a panel.
- `uiautomator dump` hangs on pages that move or hold long text. Use `cdp.mjs`, or `adb shell input tap` with the place taken from a picture.
- Code that asks for `isTrusted` needs real touches: `adb shell input tap` and `swipe`.
- A page of your own: `adb reverse tcp:8000 tcp:8000`, then `http://localhost:8000`. Only in debug builds.
- The dialog with the permissions is skipped, so installing is not tested by this.

Afterwards remove test data, the `adb reverse`, and put back the build that was installed before.

## What to cover

- Every feature, with real content, not only that a screen opens.
- Several different sites when `matches` is broad, among them one with a strict content policy (`github.com`) and one with Trusted Types (`youtube.com`).
- A page the extension cannot read, such as an empty tab: the panel must say so.
- Closing the panel, closing Pov and opening it again: data is still there, secrets are not.
- Light and dark, a narrow screen, the keyboard open.
- For a panel with long work: closing it in the middle.

Buttons that write into other apps of the user, such as notes or messages, are not pressed without their permission: an app they already allowed opens without a question.

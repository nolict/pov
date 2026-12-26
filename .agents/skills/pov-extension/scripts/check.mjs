// node check.mjs <folder>: the rules Pov applies when it installs an extension, and permissions that are not used.
import { existsSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';

const folder = process.argv[2];
if (!folder) {
  console.error('Usage: node check.mjs <folder with manifest.json>');
  process.exit(2);
}
const problems = [];
const check = (valid, problem) => { if (!valid) problems.push(problem); };
const manifest = JSON.parse(readFileSync(join(folder, 'manifest.json'), 'utf8'));
const { icon, content, panel, settings, background, files = [], permissions = [], matches = [], menu = [], theme } = manifest;

check(manifest.apiVersion === 1, 'apiVersion must be 1');
check(/^[a-z0-9][a-z0-9-]{0,48}[a-z0-9]$/.test(manifest.id), 'id may have 2 to 50 of a-z, 0-9 and - inside');
check(manifest.name?.trim(), 'name is missing');
check(/^\d{1,6}(\.\d{1,6}){0,3}$/.test(manifest.version), 'version must look like 1.0.0');

const KNOWN = ['menu', 'panel', 'theme', 'storage', 'capture', 'background', 'tabs', 'network', 'clipboard'];
for (const name of permissions) check(KNOWN.includes(name), `unknown permission: ${name}`);
const needs = { menu: menu.length, panel, background, theme };
for (const [name, used] of Object.entries(needs)) check(!used || permissions.includes(name), `missing permission: ${name}`);

const MATCH = /^(\*|https?):\/\/(\*|(?:\*\.)?[a-z0-9-]+(?:\.[a-z0-9-]+)*)(:\d{1,5})?(\/[!-~]*)$/;
check(matches.length <= 50, 'at most 50 matches');
for (const text of matches) check(MATCH.test(text) && text.length <= 200 && text.split('*').length <= 7, `invalid match: ${text}`);
check(!content?.js && !content?.css || matches.length, 'content needs matches');

check(menu.length <= 8, 'at most 8 menu items');
check(new Set(menu.map(({ id }) => id)).size === menu.length, 'menu ids must differ');
for (const { id, title, places = [], panel: opens } of menu) {
  check(id && title?.trim(), 'a menu item needs id and title');
  for (const place of places) check(['page', 'link', 'image'].includes(place), `unknown menu place: ${place}`);
  check(!opens || panel, `menu item ${id} opens a panel, but there is none`);
}

const light = (hex) => {
  const [r, g, b] = [1, 3, 5].map((at) => parseInt(hex.slice(at, at + 2), 16) / 255).map((c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4));
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
};
const contrast = (a, b) => {
  const [low, high] = [light(a), light(b)].sort((x, y) => x - y);
  return (high + 0.05) / (low + 0.05);
};
if (theme) check(theme.light || theme.dark, 'a theme needs light or dark colors');
for (const colors of [theme?.light, theme?.dark].filter(Boolean)) {
  const wrong = ['primary', 'background', 'surface', 'text'].filter((key) => !/^#[0-9A-Fa-f]{6}$/.test(colors[key]));
  for (const key of wrong) problems.push(`the theme color ${key} must look like #1a2b3c`);
  if (!wrong.length) check(contrast(colors.text, colors.background) >= 4.5 && contrast(colors.text, colors.surface) >= 4.5, 'the contrast of the theme text must be at least 4.5');
}

const typed = [[icon, '.png'], [content?.js, '.js'], [content?.css, '.css'], [panel, '.html'], [settings, '.html'], [background?.js, '.js']].filter(([name]) => name);
for (const [name, ending] of typed) check(name.endsWith(ending), `${name} must be a ${ending} file`);
check(files.length <= 20, 'at most 20 files');
for (const name of files) check(/\.(js|css|html|svg|png)$/.test(name), `files may not hold ${name}`);
const names = [...new Set(['manifest.json', ...typed.map(([name]) => name), ...files])];
for (const name of names) {
  const path = join(folder, name);
  if (!/^[A-Za-z0-9_-][A-Za-z0-9._-]{0,99}$/.test(name)) problems.push(`not a plain file name: ${name}`);
  else if (!existsSync(path)) problems.push(`missing file: ${name}`);
  else check(statSync(path).size <= (name === 'manifest.json' ? 64 << 10 : 2 << 20), `too large: ${name}`);
}

const code = names.filter((name) => /\.(js|html)$/.test(name) && existsSync(join(folder, name))).map((name) => readFileSync(join(folder, name), 'utf8')).join('\n');
const uses = { capture: /\.capture\b/, clipboard: /\.clipboard\b/, network: /\.network\b/, storage: /\.(storage|session)\b/, tabs: /\.tabs\b/ };
for (const [name, pattern] of Object.entries(uses)) check(!permissions.includes(name) || pattern.test(code), `permission is not used: ${name}`);

if (problems.length) {
  console.error(problems.join('\n'));
  process.exit(1);
}
// push.sh reads these two lines.
console.log(`${manifest.id} ${manifest.version}\n${names.join(' ')}`);

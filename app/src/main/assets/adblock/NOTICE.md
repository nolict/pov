# Adblock filter & resource attribution

Pov Browser bundles the following third-party filter lists, scriptlet resources
and domain data inside the APK. Network updates only download updated filter
list text over HTTPS; scriptlet resources are not downloaded at runtime.

| Component | Source | License |
|---|---|---|
| Brave Default Adblock filter sources (uBlock Origin filters, 2020-2026 filters, general/badware/resource abuse/unbreak/quick fixes/link shorteners, EasyList, URLhaus blocklist, Brave Unbreak/Specific/Social/Android-specific/SugarCoat) | https://github.com/brave/adblock-rust `data/brave` / Brave list catalog | Mixed per-list licenses; see list headers and `licenses/LICENSE-GPL-3.0.txt`, `licenses/LICENSE-CC-BY-SA-3.0.txt`, `licenses/LICENSE-URLHAUS-MIT.txt`, `licenses/LICENSE-MPL-2.0.txt` |
| Brave component lists (First Party, Cookie Notices, Annoyances, Mobile App Promo, Fanboy Social) | https://github.com/brave/adblock-lists, https://secure.fanboy.co.nz, https://github.com/uBlockOrigin/uAssets, https://easylist-downloads.adblockplus.org | GPL-3.0 / CC-BY-SA 3.0 (`licenses/LICENSE-GPL-3.0.txt`, `licenses/LICENSE-CC-BY-SA-3.0.txt`) |
| uBlock Origin filter lists (uAssets) | https://github.com/uBlockOrigin/uAssets | GPL-3.0 (`licenses/LICENSE-GPL-3.0.txt`) |
| EasyList / EasyPrivacy | https://easylist.to / https://github.com/easylist/easylist | GPL-3.0 / CC-BY-SA 3.0 (`licenses/LICENSE-GPL-3.0.txt`, `licenses/LICENSE-CC-BY-SA-3.0.txt`) |
| URLhaus Malicious URL Blocklist (malware-filter) | https://gitlab.com/malware-filter/urlhaus-filter | MIT / CC0 (`licenses/LICENSE-URLHAUS-MIT.txt`) |
| ABPindo (Indonesian filter list) | https://github.com/ABPindo/indonesianadblockrules | GPL-3.0 / CC-BY-SA 3.0 (`licenses/LICENSE-ABPINDO.txt`) |
| Brave scriptlet/redirect resources (`resources.json`) | https://github.com/brave/adblock-resources + https://github.com/brave/adblock-rust | MPL-2.0 (`licenses/LICENSE-MPL-2.0.txt`) |
| Procedural filter executor (`js/procedural.js`, derived from `procedural_filters.ts`) | https://github.com/brave/brave-core | MPL-2.0 (`licenses/LICENSE-MPL-2.0.txt`) |
| Public Suffix List (`public_suffix_list.dat`) | https://publicsuffix.org / https://github.com/publicsuffix/list | MPL-2.0 (`licenses/LICENSE-MPL-2.0.txt`) |
| adblock-rust filtering engine (compiled into `libpov_core.so`) | https://github.com/brave/adblock-rust (crate `adblock` 0.14.0) | MPL-2.0 (`licenses/LICENSE-MPL-2.0.txt`) |

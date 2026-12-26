#!/usr/bin/env bash
# push.sh <folder>: puts an extension into the first profile of a debug build of Pov, without a GitHub release.
set -euo pipefail
folder=${1:?Usage: push.sh <folder>}
app=${POV_PACKAGE:-com.pov.browser.ext}
here=$(cd "$(dirname "$0")" && pwd)

checked=$(node "$here/check.mjs" "$folder")
id=$(head -n 1 <<<"$checked" | cut -d ' ' -f 1)
read -ra files <<<"$(tail -n 1 <<<"$checked")"
work=/data/local/tmp/pov-extension
target=files/extensions/p1/$id
state=$(mktemp)
trap 'rm -f "$state"; adb shell rm -rf "$work"' EXIT
printf '{"repo":"local/%s","enabled":true}' "$id" >"$state"

adb shell "rm -rf $work && mkdir -p $work/package"
adb push -q "${files[@]/#/$folder/}" "$work/package/" >/dev/null
adb push -q "$state" "$work/state.json" >/dev/null
adb shell chmod -R a+rX "$work"
adb shell am force-stop "$app"
# An installed extension keeps its state, so that it still knows its repository.
adb shell "run-as $app sh -c 'rm -rf $target/package && mkdir -p $target && cp -r $work/package $target/ && { [ -f $target/state.json ] || cp $work/state.json $target/; }'"
echo "$checked"

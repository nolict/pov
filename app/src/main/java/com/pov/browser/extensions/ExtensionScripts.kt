package com.pov.browser.extensions

import org.json.JSONObject

/** Builds the JavaScript that runs an extension inside a page. */
internal object ExtensionScripts {
    const val BRIDGE = "PovExtensionBridge"

    fun wrap(id: String, token: String, js: String, css: String): String {
        val out = StringBuilder()
        if (css.isNotBlank()) {
            out.append("(function(){try{var css=").append(JSONObject.quote(css)).append(';')
                .append("function add(){try{var s=document.createElement('style');")
                .append("s.setAttribute('data-pov-ext',").append(JSONObject.quote(id)).append(");")
                .append("s.textContent=css;(document.head||document.documentElement||document).appendChild(s);}catch(e){}}")
                .append("if(document.head||document.documentElement)add();")
                .append("else document.addEventListener('DOMContentLoaded',add,{once:true});}catch(e){}})();\n")
        }
        if (js.isNotBlank()) {
            out.append("(function(){try{\n")
                .append("var __povId=").append(JSONObject.quote(id)).append(";\n")
                .append("var __povToken=").append(JSONObject.quote(token)).append(";\n")
                .append(SHIM)
                .append("\n(function(chrome,browser){\n")
                .append(js)
                .append("\n}).call(window,__povChrome,__povChrome);\n")
                .append("}catch(e){try{window.").append(BRIDGE).append(".log(__povToken,__povId,String(e&&e.stack||e));}catch(_){}}})();\n")
        }
        return out.toString()
    }

    private val SHIM = """
var __povNative = window.$BRIDGE;
if (!__povNative) return;
var __povListeners = [];
function __povAll() {
  try { return JSON.parse(__povNative.storageAll(__povToken, __povId) || "{}"); } catch (e) { return {}; }
}
function __povGet(keys, cb) {
  var all = __povAll(), out = {};
  if (keys === null || keys === undefined) {
    out = all;
  } else if (typeof keys === "string") {
    if (Object.prototype.hasOwnProperty.call(all, keys)) out[keys] = all[keys];
  } else if (Object.prototype.toString.call(keys) === "[object Array]") {
    for (var i = 0; i < keys.length; i++) {
      if (Object.prototype.hasOwnProperty.call(all, keys[i])) out[keys[i]] = all[keys[i]];
    }
  } else if (typeof keys === "object") {
    for (var k in keys) {
      if (!Object.prototype.hasOwnProperty.call(keys, k)) continue;
      out[k] = Object.prototype.hasOwnProperty.call(all, k) ? all[k] : keys[k];
    }
  }
  if (typeof cb === "function") {
    try { cb(out); } catch (e) { setTimeout(function () { throw e; }, 0); }
  }
  return Promise.resolve(out);
}
function __povSet(items, cb) {
  try { __povNative.storageSet(__povToken, __povId, JSON.stringify(items || {})); } catch (e) {}
  if (typeof cb === "function") { try { cb(); } catch (e) { setTimeout(function () { throw e; }, 0); } }
  return Promise.resolve();
}
function __povRemove(keys, cb) {
  var list = typeof keys === "string" ? [keys] : (keys || []);
  try { __povNative.storageRemove(__povToken, __povId, JSON.stringify(list)); } catch (e) {}
  if (typeof cb === "function") { try { cb(); } catch (e) { setTimeout(function () { throw e; }, 0); } }
  return Promise.resolve();
}
var __povLocal = {
  get: __povGet,
  set: __povSet,
  remove: __povRemove,
  clear: function (cb) {
    var all = __povAll();
    return __povRemove(Object.keys(all), cb);
  }
};
var __povChrome = {
  runtime: {
    id: __povId,
    getURL: function (path) {
      return "https://pov-extension.invalid/" + __povId + "/" + String(path || "").replace(/^\/+/, "");
    },
    sendMessage: function (message, cb) {
      var replied = false;
      function reply(value) {
        if (replied) return;
        replied = true;
        if (typeof cb === "function") cb(value);
      }
      for (var i = 0; i < __povListeners.length; i++) {
        try { __povListeners[i](message, { id: __povId }, reply); } catch (e) {}
      }
      if (__povListeners.length === 0 && typeof cb === "function") cb(undefined);
      return Promise.resolve(undefined);
    },
    onMessage: {
      addListener: function (fn) { if (typeof fn === "function") __povListeners.push(fn); },
      removeListener: function (fn) {
        var i = __povListeners.indexOf(fn);
        if (i >= 0) __povListeners.splice(i, 1);
      }
    }
  },
  storage: { local: __povLocal, sync: __povLocal }
};
""".trimIndent()
}

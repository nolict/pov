package com.pov.browser.extensions

import org.json.JSONObject

/** Builds the JavaScript that runs an extension inside a page, popup or background host. */
internal object ExtensionScripts {
    const val BRIDGE = "PovExtensionBridge"
    const val HOST_BRIDGE = "PovExtensionHostBridge"

    fun baseUrl(id: String): String = "https://pov-extension.invalid/$id/"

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
                .append("var __povNative=window.").append(BRIDGE).append(";\n")
                .append("if(!__povNative)return;\n")
                .append(STORAGE_JS)
                .append(CONTENT_API_JS)
                .append("\n(function(chrome,browser){\n")
                .append(js)
                .append("\n}).call(window,__povChrome,__povChrome);\n")
                .append("}catch(e){try{window.").append(BRIDGE).append(".log(__povToken,__povId,String(e&&e.stack||e));}catch(_){}}})();\n")
        }
        return out.toString()
    }

    /** The shim that must run before a popup page's own scripts. */
    fun hostShim(id: String, token: String, baseUrl: String): String = buildString {
        append("(function(){try{\n")
        append("var __povId=").append(JSONObject.quote(id)).append(";\n")
        append("var __povBase=").append(JSONObject.quote(baseUrl)).append(";\n")
        append("var __povToken=").append(JSONObject.quote(token)).append(";\n")
        append("var __povNative=window.").append(HOST_BRIDGE).append(";\n")
        append("if(!__povNative)return;\n")
        append(STORAGE_JS)
        append(HOST_API_JS)
        append("}catch(e){}})();\n")
    }

    /** Runs background scripts in the hidden host and reports them as installed. */
    fun background(id: String, token: String, js: String): String = buildString {
        append(hostShim(id, token, baseUrl(id)))
        append("(function(){\n")
        append("var __povId=").append(JSONObject.quote(id)).append(";\n")
        append("var __povToken=").append(JSONObject.quote(token)).append(";\n")
        append("try{\n")
        append("var __povNative=window.").append(HOST_BRIDGE).append(";\n")
        append(js)
        append("\n}catch(e){try{window.").append(HOST_BRIDGE).append(".log(__povToken,__povId,String(e&&e.stack||e));}catch(_){}})();\n")
        append("try{window.__povExtensionInstalled&&window.__povExtensionInstalled();}catch(e){}\n")
    }

    private val STORAGE_JS = """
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
  clear: function (cb) { return __povRemove(Object.keys(__povAll()), cb); }
};
""".trimIndent() + "\n"

    private val CONTENT_API_JS = """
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
      try { __povNative.sendMessage(__povToken, __povId, JSON.stringify(message === undefined ? null : message)); } catch (e) {}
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
""".trimIndent() + "\n"

    private val HOST_API_JS = """
var __povInstalled = [], __povMenu = [];
function __povCall(fn, args) { try { fn.apply(null, args); } catch (e) { try { __povNative.log(__povToken, __povId, String(e && e.stack || e)); } catch (_) {} } }
var __povChrome = {
  runtime: {
    id: __povId,
    getURL: function (path) { return __povBase + String(path || "").replace(/^\/+/, ""); },
    getManifest: function () { return {}; },
    setUninstallURL: function () {},
    openOptionsPage: function (cb) {
      try { __povNative.openOptionsPage(__povToken, __povId); } catch (e) {}
      if (typeof cb === "function") cb();
      return Promise.resolve();
    },
    sendMessage: function (message, cb) {
      try { __povNative.sendMessage(__povToken, __povId, JSON.stringify(message === undefined ? null : message)); } catch (e) {}
      if (typeof cb === "function") cb(undefined);
      return Promise.resolve(undefined);
    },
    onInstalled: { addListener: function (fn) { if (typeof fn === "function") __povInstalled.push(fn); } },
    onMessage: { addListener: function (fn) { if (typeof fn === "function") __povListeners.push(fn); } }
  },
  storage: { local: __povLocal, sync: __povLocal },
  contextMenus: {
    create: function (props, cb) {
      var options = props || {};
      var itemId = options.id !== undefined && options.id !== null ? String(options.id) : "pov-" + Math.random().toString(36).slice(2);
      try {
        __povNative.contextMenuCreate(__povToken, __povId, JSON.stringify({
          id: itemId,
          title: options.title || "",
          parentId: options.parentId === undefined || options.parentId === null ? null : String(options.parentId),
          documentUrlPatterns: options.documentUrlPatterns || [],
          contexts: options.contexts || []
        }));
      } catch (e) {}
      if (typeof cb === "function") cb();
      return itemId;
    },
    onClicked: { addListener: function (fn) { if (typeof fn === "function") __povMenu.push(fn); } },
    remove: function (itemId, cb) {
      try { __povNative.contextMenuRemove(__povToken, __povId, String(itemId)); } catch (e) {}
      if (typeof cb === "function") cb();
      return Promise.resolve();
    },
    removeAll: function (cb) {
      try { __povNative.contextMenuRemoveAll(__povToken, __povId); } catch (e) {}
      if (typeof cb === "function") cb();
      return Promise.resolve();
    }
  },
  downloads: {
    download: function (options, cb) {
      var opts = options || {};
      var result = -1;
      try { result = __povNative.download(__povToken, __povId, String(opts.url || ""), String(opts.filename || "")); } catch (e) {}
      if (typeof cb === "function") cb(result);
      return Promise.resolve(result);
    }
  },
  action: {
    openPopup: function () {
      try { __povNative.openActionPopup(__povToken, __povId); } catch (e) {}
      return Promise.resolve();
    },
    setBadgeText: function () {},
    setBadgeBackgroundColor: function () {},
    setTitle: function () {}
  },
  tabs: {
    query: function (query, cb) {
      var tabs = [];
      try { tabs = JSON.parse(__povNative.tabsQuery(__povToken, __povId, JSON.stringify(query || {})) || "[]"); } catch (e) {}
      if (typeof cb === "function") cb(tabs);
      return Promise.resolve(tabs);
    },
    create: function (props, cb) {
      var url = typeof props === "string" ? props : ((props && props.url) || "about:blank");
      var tab = { id: -1, url: url, active: true };
      try { tab = JSON.parse(__povNative.tabsCreate(__povToken, __povId, url) || "{}"); } catch (e) {}
      if (typeof cb === "function") cb(tab);
      return Promise.resolve(tab);
    }
  }
};
window.chrome = __povChrome;
window.__povExtensionInstalled = function () { for (var i = 0; i < __povInstalled.length; i++) __povCall(__povInstalled[i], [{ reason: "install" }]); };
window.__povExtensionMessage = function (json) {
  var message; try { message = JSON.parse(json); } catch (e) { message = json; }
  for (var i = 0; i < __povListeners.length; i++) __povCall(__povListeners[i], [message, { id: "background" }, function () {}]);
};
window.__povExtensionContextMenu = function (itemId, pageUrl) {
  var info = { menuItemId: itemId, pageUrl: pageUrl, frameUrl: pageUrl };
  for (var i = 0; i < __povMenu.length; i++) __povCall(__povMenu[i], [info, { id: -1, url: pageUrl }]);
};
""".trimIndent() + "\n"
}

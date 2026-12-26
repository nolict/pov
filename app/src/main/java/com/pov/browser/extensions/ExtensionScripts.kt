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
                .append(
                    "window.__povExtensionTabMessage=function(requestId,json){\n" +
                        "var message;try{message=JSON.parse(json);}catch(e){message=json;}\n" +
                        "var responded=false,pending=false;\n" +
                        "function respond(value){if(responded)return;responded=true;var encoded;try{encoded=JSON.stringify(value===undefined?null:value);}catch(e){encoded='null';}try{__povNative.tabReply(__povToken,__povId,requestId,encoded);}catch(e){}}\n" +
                        "var sender={id:__povId};\n" +
                        "for(var i=0;i<__povListeners.length;i++){try{var r=__povListeners[i](message,sender,respond);if(r===true)pending=true;else if(r&&typeof r.then==='function'){pending=true;r.then(respond,function(){respond(undefined);});}}catch(e){}}\n" +
                        "if(!responded)setTimeout(function(){if(__povListeners.length===0){try{__povNative.tabReply(__povToken,__povId,requestId,'__NO_LISTENER__');}catch(e){}}else{respond(undefined);}},pending?5000:30);\n" +
                        "};\n",
                )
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
        append("window.__povExtensionReady=function(){try{__povNative.backgroundReady(__povToken,__povId);}catch(e){}};\n")
        append("}catch(e){try{window.").append(HOST_BRIDGE).append(".log(__povToken,__povId,String(e&&e.stack||e));}catch(_){}}})();\n")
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
var __povStorageListeners = [];
var __povStorageOnChanged = {
  addListener: function (fn) {
    if (typeof fn === "function" && __povStorageListeners.indexOf(fn) < 0) __povStorageListeners.push(fn);
  },
  removeListener: function (fn) {
    var i = __povStorageListeners.indexOf(fn);
    if (i >= 0) __povStorageListeners.splice(i, 1);
  },
  hasListener: function (fn) { return __povStorageListeners.indexOf(fn) >= 0; }
};
function __povNotifyStorage(changes) {
  if (!changes || Object.keys(changes).length === 0) return;
  for (var i = 0; i < __povStorageListeners.length; i++) {
    try { __povStorageListeners[i](changes, "local"); } catch (e) {}
  }
}
function __povSet(items, cb) {
  var before = __povAll();
  items = items || {};
  try { __povNative.storageSet(__povToken, __povId, JSON.stringify(items)); } catch (e) {}
  var changes = {};
  for (var k in items) {
    if (!Object.prototype.hasOwnProperty.call(items, k)) continue;
    var oldValue = before[k];
    if (JSON.stringify(oldValue) !== JSON.stringify(items[k])) {
      changes[k] = { oldValue: oldValue, newValue: items[k] };
    }
  }
  __povNotifyStorage(changes);
  if (typeof cb === "function") { try { cb(); } catch (e) { setTimeout(function () { throw e; }, 0); } }
  return Promise.resolve();
}
function __povRemove(keys, cb) {
  var before = __povAll();
  var list = typeof keys === "string" ? [keys] : (keys || []);
  try { __povNative.storageRemove(__povToken, __povId, JSON.stringify(list)); } catch (e) {}
  var changes = {};
  for (var i = 0; i < list.length; i++) {
    if (Object.prototype.hasOwnProperty.call(before, list[i])) changes[list[i]] = { oldValue: before[list[i]] };
  }
  __povNotifyStorage(changes);
  if (typeof cb === "function") { try { cb(); } catch (e) { setTimeout(function () { throw e; }, 0); } }
  return Promise.resolve();
}
var __povPending = {};
var __povSeq = 0;
window.__povDeliverReply = function (requestId, responseJson) {
  var handler = __povPending[requestId];
  if (!handler) return;
  delete __povPending[requestId];
  var response;
  try { response = JSON.parse(responseJson); } catch (e) { response = undefined; }
  handler(response);
};
function __povSend(message, cb) {
  var requestId = __povId + ":" + (++__povSeq) + ":" + Math.random().toString(36).slice(2);
  return new Promise(function (resolve) {
    __povPending[requestId] = function (response) {
      resolve(response);
      if (typeof cb === "function") { try { cb(response); } catch (e) {} }
    };
    try {
      __povNative.sendMessage(__povToken, __povId, requestId, JSON.stringify(message === undefined ? null : message));
    } catch (e) {
      var handler = __povPending[requestId];
      delete __povPending[requestId];
      handler(undefined);
    }
  });
}
var __povI18nMessages = null;
function __povI18n() {
  if (__povI18nMessages === null) {
    try { __povI18nMessages = JSON.parse(__povNative.i18nMessages(__povToken, __povId) || "{}"); } catch (e) { __povI18nMessages = {}; }
  }
  return __povI18nMessages;
}
function __povGetMessage(name, substitutions) {
  var entry = __povI18n()[name];
  var message = entry && typeof entry.message === "string" ? entry.message : "";
  if (!message) return "";
  if (substitutions !== undefined && substitutions !== null) {
    var subs = Object.prototype.toString.call(substitutions) === "[object Array]" ? substitutions : [substitutions];
    message = message.replace(/\$(\d)/g, function (match, digit) {
      var value = subs[parseInt(digit, 10) - 1];
      return value === undefined ? match : String(value);
    });
  }
  return message;
}
var __povI18nApi = {
  getMessage: __povGetMessage,
  getUILanguage: function () { return (navigator.language || "en").replace("-", "_"); },
  getAcceptLanguages: function (cb) {
    var list = [(navigator.language || "en").replace("-", "_")];
    if (typeof cb === "function") cb(list);
    return Promise.resolve(list);
  }
};
var __povLocal = {
  get: __povGet,
  set: __povSet,
  remove: __povRemove,
  clear: function (cb) { return __povRemove(Object.keys(__povAll()), cb); },
  onChanged: __povStorageOnChanged
};
""".trimIndent() + "\n"

    private val CONTENT_API_JS = """
var __povChrome = {
  runtime: {
    id: __povId,
    getURL: function (path) {
      return "https://pov-extension.invalid/" + __povId + "/" + String(path || "").replace(/^\/+/, "");
    },
    sendMessage: function (message, cb) { return __povSend(message, cb); },
    onMessage: {
      addListener: function (fn) { if (typeof fn === "function") __povListeners.push(fn); },
      removeListener: function (fn) {
        var i = __povListeners.indexOf(fn);
        if (i >= 0) __povListeners.splice(i, 1);
      }
    }
  },
  i18n: __povI18nApi,
  storage: { local: __povLocal, sync: __povLocal, session: __povLocal, onChanged: __povStorageOnChanged }
};
""".trimIndent() + "\n"

    private val HOST_API_JS = """
var __povInstalled = [], __povMenu = [];
var __povLastError = null;
var __povTabPending = {};
var __povTabSeq = 0;
function __povCall(fn, args) { try { fn.apply(null, args); } catch (e) { try { __povNative.log(__povToken, __povId, String(e && e.stack || e)); } catch (_) {} } }
var __povAlarmTimers = {};
var __povAlarmSpecs = {};
var __povAlarmListeners = [];
function __povAlarmFire(name) {
  var item = __povAlarmSpecs[name];
  if (!item) return;
  var alarm = { name: name, scheduledTime: Date.now(), periodInMinutes: item.periodInMinutes };
  for (var i = 0; i < __povAlarmListeners.length; i++) __povCall(__povAlarmListeners[i], [alarm]);
}
function __povAlarmSchedule(name, info) {
  if (__povAlarmTimers[name]) { clearTimeout(__povAlarmTimers[name]); clearInterval(__povAlarmTimers[name]); delete __povAlarmTimers[name]; }
  info = info || {};
  __povAlarmSpecs[name] = info;
  var delay;
  if (typeof info.when === "number") delay = Math.max(0, info.when - Date.now());
  else if (typeof info.delayInMinutes === "number") delay = Math.max(1000, info.delayInMinutes * 60000);
  else delay = 60000;
  var period = typeof info.periodInMinutes === "number" && info.periodInMinutes > 0 ? Math.max(1000, info.periodInMinutes * 60000) : 0;
  __povAlarmTimers[name] = setTimeout(function () {
    __povAlarmFire(name);
    if (period) __povAlarmTimers[name] = setInterval(function () { __povAlarmFire(name); }, period);
  }, delay);
}
var __povAlarms = {
  create: function (name, info, cb) {
    if (typeof name === "object" && name !== null) { cb = info; info = name; name = ""; }
    if (typeof info === "function") { cb = info; info = {}; }
    __povAlarmSchedule(String(name == null ? "" : name), info || {});
    if (typeof cb === "function") cb();
    return Promise.resolve();
  },
  get: function (name, cb) {
    if (typeof name === "function") { cb = name; name = ""; }
    name = String(name == null ? "" : name);
    var item = __povAlarmSpecs[name];
    var alarm = item ? { name: name, scheduledTime: Date.now(), periodInMinutes: item.periodInMinutes } : undefined;
    if (typeof cb === "function") cb(alarm);
    return Promise.resolve(alarm);
  },
  getAll: function (cb) {
    var list = [];
    for (var k in __povAlarmSpecs) if (Object.prototype.hasOwnProperty.call(__povAlarmSpecs, k)) {
      list.push({ name: k, scheduledTime: Date.now(), periodInMinutes: __povAlarmSpecs[k].periodInMinutes });
    }
    if (typeof cb === "function") cb(list);
    return Promise.resolve(list);
  },
  clear: function (name, cb) {
    name = String(name == null ? "" : name);
    var had = !!__povAlarmSpecs[name];
    if (__povAlarmTimers[name]) { clearTimeout(__povAlarmTimers[name]); clearInterval(__povAlarmTimers[name]); delete __povAlarmTimers[name]; }
    delete __povAlarmSpecs[name];
    if (typeof cb === "function") cb(had);
    return Promise.resolve(had);
  },
  clearAll: function (cb) {
    var had = false;
    for (var k in __povAlarmSpecs) had = true;
    for (var j in __povAlarmTimers) { clearTimeout(__povAlarmTimers[j]); clearInterval(__povAlarmTimers[j]); }
    __povAlarmTimers = {};
    __povAlarmSpecs = {};
    if (typeof cb === "function") cb(had);
    return Promise.resolve(had);
  },
  onAlarm: { addListener: function (fn) { __povAlarmListeners.push(fn); } }
};
var __povSidePanelPath = null;
var __povScripting = {
  executeScript: function (injection, cb) {
    injection = injection || {};
    var payload = {
      method: "executeScript",
      target: injection.target || {},
      files: injection.files || [],
      func: typeof injection.func === "function" ? injection.func.toString() : (injection.func ? String(injection.func) : null),
      args: injection.args || []
    };
    try { __povNative.scripting(__povToken, __povId, JSON.stringify(payload)); } catch (e) {}
    if (typeof cb === "function") cb([]);
    return Promise.resolve([]);
  },
  insertCSS: function (injection, cb) {
    injection = injection || {};
    try {
      __povNative.scripting(__povToken, __povId, JSON.stringify({
        method: "insertCSS", target: injection.target || {}, css: String(injection.css || "")
      }));
    } catch (e) {}
    if (typeof cb === "function") cb();
    return Promise.resolve();
  },
  removeCSS: function (injection, cb) {
    injection = injection || {};
    try {
      __povNative.scripting(__povToken, __povId, JSON.stringify({
        method: "removeCSS", target: injection.target || {}, css: String(injection.css || "")
      }));
    } catch (e) {}
    if (typeof cb === "function") cb();
    return Promise.resolve();
  }
};
var __povSidePanel = {
  open: function (options, cb) {
    try { __povNative.openSidePanel(__povToken, __povId, (options && options.path) || __povSidePanelPath || ""); } catch (e) {}
    if (typeof cb === "function") cb();
    return Promise.resolve();
  },
  setOptions: function (options, cb) {
    if (options && options.path) __povSidePanelPath = String(options.path);
    if (typeof cb === "function") cb();
    return Promise.resolve();
  },
  getOptions: function (options, cb) {
    var value = { enabled: true };
    if (__povSidePanelPath) value.path = __povSidePanelPath;
    if (typeof cb === "function") cb(value);
    return Promise.resolve(value);
  },
  setPanelBehavior: function (options, cb) {
    if (typeof cb === "function") cb();
    return Promise.resolve();
  }
};
var __povChrome = {
  runtime: {
    id: __povId,
    getURL: function (path) { return __povBase + String(path || "").replace(/^\/+/, ""); },
    getManifest: function () { return {}; },
    get lastError() { return __povLastError; },
    setUninstallURL: function () {},
    getPlatformInfo: function (cb) {
      var info = { os: "android", arch: "arm64", nacl_arch: "arm64" };
      if (typeof cb === "function") cb(info);
      return Promise.resolve(info);
    },
    sendNativeMessage: function (host, message, cb) {
      if (typeof cb === "function") cb(undefined);
      return Promise.resolve(undefined);
    },
    connect: function (connectInfo) {
      var messageListeners = [], disconnectListeners = [];
      var port = {
        name: (connectInfo && connectInfo.name) || "",
        sender: { id: __povId },
        postMessage: function () {},
        disconnect: function () {
          for (var i = 0; i < disconnectListeners.length; i++) {
            try { disconnectListeners[i](port); } catch (e) {}
          }
        },
        onMessage: {
          addListener: function (fn) { if (typeof fn === "function") messageListeners.push(fn); },
          removeListener: function (fn) {
            var i = messageListeners.indexOf(fn);
            if (i >= 0) messageListeners.splice(i, 1);
          }
        },
        onDisconnect: {
          addListener: function (fn) { if (typeof fn === "function") disconnectListeners.push(fn); },
          removeListener: function (fn) {
            var i = disconnectListeners.indexOf(fn);
            if (i >= 0) disconnectListeners.splice(i, 1);
          }
        }
      };
      return port;
    },
    onConnect: { addListener: function () {}, removeListener: function () {} },
    openOptionsPage: function (cb) {
      try { __povNative.openOptionsPage(__povToken, __povId); } catch (e) {}
      if (typeof cb === "function") cb();
      return Promise.resolve();
    },
    sendMessage: function (message, cb) { return __povSend(message, cb); },
    onInstalled: {
      addListener: function (fn) { if (typeof fn === "function") __povInstalled.push(fn); },
      removeListener: function (fn) {
        var i = __povInstalled.indexOf(fn);
        if (i >= 0) __povInstalled.splice(i, 1);
      }
    },
    onMessage: {
      addListener: function (fn) { if (typeof fn === "function") __povListeners.push(fn); },
      removeListener: function (fn) {
        var i = __povListeners.indexOf(fn);
        if (i >= 0) __povListeners.splice(i, 1);
      }
    }
  },
  storage: { local: __povLocal, sync: __povLocal, session: __povLocal, onChanged: __povStorageOnChanged },
  i18n: __povI18nApi,
  extension: {
    getURL: function (path) { return __povBase + String(path || "").replace(/^\/+/, ""); },
    getViews: function () { return []; },
    inIncognitoContext: false
  },
  windows: {
    WINDOW_ID_NONE: -1,
    getCurrent: function (options, cb) {
      if (typeof options === "function") { cb = options; options = {}; }
      var win = { id: 1, type: "normal", focused: true };
      if (typeof cb === "function") cb(win);
      return Promise.resolve(win);
    },
    create: function (props, cb) {
      var url = (props && props.url) || "";
      var target = Array.isArray(url) ? url[0] : url;
      try { __povNative.tabsCreate(__povToken, __povId, String(target || "")); } catch (e) {}
      var win = { id: 1, type: (props && props.type) || "normal", focused: true };
      if (typeof cb === "function") cb(win);
      return Promise.resolve(win);
    }
  },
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
    setTitle: function () {},
    setPopup: function () {},
    onClicked: { addListener: function () {}, removeListener: function () {} }
  },
  alarms: __povAlarms,
  scripting: __povScripting,
  sidePanel: __povSidePanel,
  commands: {
    getAll: function (cb) {
      if (typeof cb === "function") cb([]);
      return Promise.resolve([]);
    },
    onCommand: { addListener: function () {}, removeListener: function () {} }
  },
  declarativeNetRequest: (function () {
    var sessionRules = [], dynamicRules = [];
    function update(rules, options) {
      options = options || {};
      var removeIds = options.removeRuleIds || [];
      var next = rules.filter(function (rule) { return removeIds.indexOf(rule.id) < 0; });
      var additions = options.addRules || [];
      for (var i = 0; i < additions.length; i++) {
        var id = additions[i] && additions[i].id;
        next = next.filter(function (rule) { return rule.id !== id; });
        next.push(additions[i]);
      }
      return next;
    }
    return {
      MAX_NUMBER_OF_DYNAMIC_RULES: 5000,
      MAX_NUMBER_OF_SESSION_RULES: 5000,
      MAX_NUMBER_OF_REGEX_RULES: 1000,
      getSessionRules: function (filter, cb) {
        if (typeof filter === "function") cb = filter;
        if (typeof cb === "function") cb(sessionRules.slice());
        return Promise.resolve(sessionRules.slice());
      },
      updateSessionRules: function (options, cb) {
        sessionRules = update(sessionRules, options);
        if (typeof cb === "function") cb();
        return Promise.resolve();
      },
      getDynamicRules: function (filter, cb) {
        if (typeof filter === "function") cb = filter;
        if (typeof cb === "function") cb(dynamicRules.slice());
        return Promise.resolve(dynamicRules.slice());
      },
      updateDynamicRules: function (options, cb) {
        dynamicRules = update(dynamicRules, options);
        if (typeof cb === "function") cb();
        return Promise.resolve();
      },
      getEnabledRulesets: function (cb) {
        if (typeof cb === "function") cb([]);
        return Promise.resolve([]);
      },
      updateEnabledRulesets: function (options, cb) {
        if (typeof cb === "function") cb();
        return Promise.resolve();
      },
      setEnabledRulesets: function (options, cb) {
        if (typeof cb === "function") cb();
        return Promise.resolve();
      }
    };
  })(),
  tabs: {
    onUpdated: { addListener: function () {}, removeListener: function () {} },
    onActivated: { addListener: function () {}, removeListener: function () {} },
    onRemoved: { addListener: function () {}, removeListener: function () {} },
    sendMessage: function (tabId, message, cb) {
      var requestId = __povId + ":tab:" + (++__povTabSeq) + ":" + Math.random().toString(36).slice(2);
      var promise = new Promise(function (resolve, reject) {
        __povTabPending[requestId] = function (encoded) {
          delete __povTabPending[requestId];
          if (encoded === "__NO_LISTENER__") {
            var err = { message: "Could not establish connection. Receiving end does not exist." };
            __povLastError = err;
            if (typeof cb === "function") { try { cb(undefined); } catch (e) {} }
            __povLastError = null;
            reject(new Error(err.message));
            return;
          }
          var value;
          try { value = JSON.parse(encoded); } catch (e) { value = undefined; }
          if (typeof cb === "function") { try { cb(value); } catch (e) {} }
          resolve(value);
        };
        try {
          __povNative.tabsSendMessage(__povToken, __povId, requestId, tabId, JSON.stringify(message === undefined ? null : message));
        } catch (e) {
          __povTabPending[requestId]("__NO_LISTENER__");
        }
      });
      if (typeof cb === "function") {
        promise.catch(function () {});
        return undefined;
      }
      return promise;
    },
    get: function (tabId, cb) {
      var tab = null;
      try {
        var all = JSON.parse(__povNative.tabsQuery(__povToken, __povId, "{}") || "[]");
        for (var i = 0; i < all.length; i++) if (all[i].id === tabId) tab = all[i];
      } catch (e) {}
      if (typeof cb === "function") cb(tab);
      return Promise.resolve(tab);
    },
    update: function (tabId, props, cb) {
      if (typeof props === "function") { cb = props; props = {}; }
      var result = null;
      try {
        var all = JSON.parse(__povNative.tabsQuery(__povToken, __povId, "{}") || "[]");
        for (var i = 0; i < all.length; i++) if (all[i].id === tabId) result = all[i];
      } catch (e) {}
      if (typeof cb === "function") cb(result);
      return Promise.resolve(result);
    },
    captureVisibleTab: function () {
      return Promise.reject(new Error("captureVisibleTab is not supported"));
    },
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
window.__povExtensionMessageDispatch = function (requestId, json) {
  var message; try { message = JSON.parse(json); } catch (e) { message = json; }
  var responded = false;
  var pending = false;
  function respond(value) {
    if (responded) return;
    responded = true;
    var encoded;
    try { encoded = JSON.stringify(value === undefined ? null : value); } catch (e) { encoded = "null"; }
    try { __povNative.sendReply(__povToken, __povId, requestId, encoded); } catch (e) {}
  }
  var sender = { id: __povId };
  for (var i = 0; i < __povListeners.length; i++) {
    try {
      var result = __povListeners[i](message, sender, respond);
      if (result === true) pending = true;
      else if (result && typeof result.then === "function") {
        pending = true;
        result.then(respond, function () { respond(undefined); });
      }
    } catch (e) {}
  }
  if (!responded) setTimeout(function () { respond(undefined); }, pending ? 5000 : 0);
};
window.__povDeliverTabReply = function (requestId, encoded) {
  var handler = __povTabPending[requestId];
  if (handler) handler(encoded);
};
window.__povExtensionContextMenu = function (itemId, pageUrl) {
  var info = { menuItemId: itemId, pageUrl: pageUrl, frameUrl: pageUrl };
  for (var i = 0; i < __povMenu.length; i++) __povCall(__povMenu[i], [info, { id: -1, url: pageUrl }]);
};
""".trimIndent() + "\n"
}

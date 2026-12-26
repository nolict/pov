package com.pov.browser

/**
 * Google login asks for a passkey with `mediation: "conditional"`, which Android WebView does not
 * support. Hold that request and run the same request as a normal passkey prompt (the one WebView
 * supports) when the user double-clicks an input.
 */
internal const val PASSKEY_CONDITIONAL_JS = """
(() => {
  if (!window.PublicKeyCredential || !navigator.credentials) return;
  const container = navigator.credentials;
  const proto = Object.getPrototypeOf(container);
  const original = proto && proto.get;
  if (typeof original !== "function" || original.__povConditional) return;
  let pending = null;

  function pick() {
    if (!pending || pending.running) return;
    const current = pending;
    current.running = true;
    const modal = Object.assign({}, current.options);
    delete modal.mediation;
    original.call(navigator.credentials, modal).then(
      (credential) => {
        if (pending === current) pending = null;
        current.resolve(credential);
      },
      (error) => {
        if (pending === current) pending = null;
        current.reject(error);
      },
    );
  }

  function patchedGet(options) {
    if (options && options.mediation === "conditional") {
      if (pending) {
        try { pending.reject(new DOMException("Replaced by a newer passkey request", "AbortError")); } catch (e) {}
      }
      return new Promise((resolve, reject) => {
        const entry = { options, resolve, reject, running: false };
        pending = entry;
        const signal = options.signal;
        if (signal) {
          if (signal.aborted) {
            pending = null;
            reject(new DOMException("The operation was aborted.", "AbortError"));
          } else {
            signal.addEventListener("abort", () => {
              if (pending === entry) pending = null;
              reject(new DOMException("The operation was aborted.", "AbortError"));
            }, { once: true });
          }
        }
      });
    }
    return original.call(navigator.credentials, options);
  }

  try {
    Object.defineProperty(proto, "get", { value: patchedGet, configurable: true, writable: true });
    proto.get.__povConditional = true;
  } catch (e) {
    try { container.get = patchedGet; } catch (e2) {}
  }

  try {
    PublicKeyCredential.isConditionalMediationAvailable = () => Promise.resolve(true);
  } catch (e) {}

  document.addEventListener("dblclick", (event) => {
    const target = event.target;
    if (!target) return;
    const tag = target.tagName;
    if (tag === "INPUT" || tag === "TEXTAREA" || target.isContentEditable) pick();
  }, true);
})();
"""

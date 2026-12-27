package com.pov.browser

import org.json.JSONObject

/** What a page plays; times are in milliseconds and [duration] is -1 for a live stream. */
data class NowPlaying(
    val playing: Boolean,
    val title: String,
    val artist: String,
    val album: String,
    val art: String?,
    val position: Long,
    val duration: Long,
    val speed: Float,
    val next: Boolean,
    val previous: Boolean,
    /** Width by height of the picture; 0 for sound only. */
    val ratio: Float,
)

/** The place of the video as parts of the page's visible width and height. */
data class VideoPlace(val left: Float, val top: Float, val width: Float, val height: Float) {
    /** Only what is on the screen is drawn, so nothing else can be shown in a small window. */
    val shown: Boolean
        get() = width >= 0.2f && height > 0f && left >= -0.02f && top >= -0.02f && left + width <= 1.02f && top + height <= 1.02f
}

/** Where a video of shape [video] is on a screen of shape [screen], without the black bars. */
internal fun centeredVideo(video: Float, screen: Float): VideoPlace =
    if (video < screen) VideoPlace((1 - video / screen) / 2, 0f, video / screen, 1f) else VideoPlace(0f, (1 - screen / video) / 2, 1f, screen / video)

internal fun parseNowPlaying(data: JSONObject): NowPlaying {
    fun text(key: String) = data.optString(key).trim().take(300)
    fun millis(key: String) = data.optDouble(key, -1.0).let { if (it.isFinite() && it in 0.0..MAX_SECONDS) (it * 1000).toLong() else -1L }
    fun positive(key: String, fallback: Float) = data.optDouble(key).toFloat().takeIf { it.isFinite() && it > 0f } ?: fallback
    return NowPlaying(
        playing = data.optBoolean("playing"),
        title = text("title"),
        artist = text("artist"),
        album = text("album"),
        art = data.optString("art").takeIf { it.startsWith("https://") || it.startsWith("data:image/") },
        position = millis("position").coerceAtLeast(0),
        duration = millis("duration"),
        speed = positive("speed", 1f),
        next = data.optBoolean("next"),
        previous = data.optBoolean("previous"),
        ratio = positive("ratio", 0f),
    )
}

internal fun parseVideoPlace(data: JSONObject): VideoPlace? {
    val place = data.optJSONArray("place")?.takeIf { it.length() == 4 } ?: return null
    val (left, top, width, height) = List(4) { place.optDouble(it).toFloat() }
    return VideoPlace(left, top, width, height).takeIf { it.left.isFinite() && it.top.isFinite() && it.width.isFinite() && it.height.isFinite() }
}

/** A year; longer is no length of a real recording. */
private const val MAX_SECONDS = 31_536_000.0

internal const val PAGE_MEDIA_PORT = "PovMedia"

/**
 * Gives every video without a poster an empty one. Otherwise the WebView draws its own, and with one video in each
 * of several frames the threads that wait for that picture are all there are: nothing draws it, and no page of the
 * app loads anymore until it restarts.
 * shortcut: videos inside a shadow root are missed, observe those roots too if a site puts many of them there.
 */
internal const val PAGE_POSTER_JS = """
(() => {
  const empty = 'data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7';
  const fill = v => { if (!(v.getAttribute('poster') || '').trim()) v.setAttribute('poster', empty); };
  document.querySelectorAll('video').forEach(fill);
  new MutationObserver(changes => {
    for (const { type, target, addedNodes } of changes) {
      if (type === 'attributes') { if (target.localName === 'video') fill(target); continue; }
      for (const node of addedNodes) {
        if (node.localName === 'video') fill(node);
        else if (node.firstElementChild) node.querySelectorAll('video').forEach(fill);
      }
    }
  }).observe(document, { childList: true, subtree: true, attributes: true, attributeFilter: ['poster'] });
})();
"""

/**
 * Tells Pov what plays in a frame and carries out its orders. Gives pages `navigator.mediaSession`, which the
 * WebView lacks, as that is where sites put the title, the picture and what "next" does.
 */
internal const val PAGE_MEDIA_JS = """
(() => {
  const port = window.PovMedia;
  if (!port) return;
  try { delete window.PovMedia; } catch (e) {}
  const frame = Math.random().toString(36).slice(2);
  const send = (type, data) => port.postMessage(JSON.stringify(Object.assign({ type, frame }, data)));
  const handlers = {};
  let media = null, meta = null, timer = 0, told = false, child = null;

  const live = m => m.srcObject instanceof MediaStream;
  // Short sounds of a page, silent clips and calls are nothing to control.
  const counts = m => !m.muted && m.volume > 0 && !live(m) && m.duration > 5;
  const on = m => !m.paused && !m.ended;

  const picture = () => {
    const size = a => Math.max(0, ...String(a.sizes || '').split(/\s+/).map(s => parseInt(s) || 0));
    const best = ((meta && meta.artwork) || []).slice().sort((a, b) => size(b) - size(a))[0];
    const og = document.querySelector('meta[property="og:image"]');
    const found = (best && best.src) || (/^data:/.test(media.poster) ? '' : media.poster) || (og && og.content) || '';
    try { return found ? new URL(found, document.baseURI).href : ''; } catch (e) { return ''; }
  };

  const tell = () => {
    timer = 0;
    if (!media) return;
    const video = media.videoWidth > 0 && media.videoHeight > 0;
    told = true;
    send('state', {
      playing: on(media) && counts(media),
      title: (meta && meta.title) || document.title || location.hostname,
      artist: (meta && meta.artist) || location.hostname.replace(/^www\./, ''),
      album: (meta && meta.album) || '',
      art: picture(),
      position: media.currentTime,
      duration: isFinite(media.duration) ? media.duration : -1,
      speed: media.playbackRate,
      next: !!handlers.nexttrack,
      previous: !!handlers.previoustrack,
      ratio: video ? media.videoWidth / media.videoHeight : 0,
    });
    if (video) place();
  };
  // Seeking and changing tracks pause for a moment.
  const soon = () => { if (!timer) timer = setTimeout(tell, 150); };

  const share = part => {
    if (window === top) send('place', { place: part });
    else parent.postMessage({ povVideoPlace: part }, '*');
  };
  const place = () => {
    let element = media, part = [0, 0, 1, 1];
    if (child) {
      element = [...document.querySelectorAll('iframe, frame, object, embed')].find(e => e.contentWindow === child.source);
      part = child.part;
    }
    if (!element || !element.isConnected) return;
    const r = element.getBoundingClientRect();
    const v = window.visualViewport;
    const width = v ? v.width : innerWidth, height = v ? v.height : innerHeight;
    const left = r.left - (v ? v.offsetLeft : 0), top_ = r.top - (v ? v.offsetTop : 0);
    share([
      (left + part[0] * r.width) / width, (top_ + part[1] * r.height) / height,
      part[2] * r.width / width, part[3] * r.height / height,
    ]);
  };
  let moving = 0;
  const moved = () => {
    if (moving || !(child || (media && told))) return;
    moving = setTimeout(() => { moving = 0; place(); }, 200);
  };
  addEventListener('scroll', moved, { capture: true, passive: true });
  addEventListener('resize', moved, { passive: true });
  addEventListener('message', e => {
    const part = e.data && e.data.povVideoPlace;
    if (!Array.isArray(part) || part.length !== 4 || !part.every(Number.isFinite)) return;
    e.stopImmediatePropagation();
    child = { source: e.source, part };
    place();
  }, true);

  const heard = e => {
    const m = e.target;
    if (!(m instanceof HTMLMediaElement)) return;
    if (m !== media) {
      if (!on(m) || !counts(m)) return;
      media = m;
      child = null;
    }
    soon();
  };
  const events = ['play', 'playing', 'pause', 'ended', 'emptied', 'seeked', 'ratechange', 'volumechange', 'durationchange', 'loadedmetadata'];
  for (const name of events) addEventListener(name, heard, true);
  // Events of players outside the document, and in shadow trees, do not get to the window.
  const watched = new WeakSet();
  const play = HTMLMediaElement.prototype.play;
  HTMLMediaElement.prototype.play = function () {
    if (!watched.has(this)) {
      watched.add(this);
      for (const name of events) this.addEventListener(name, heard);
    }
    return play.apply(this, arguments);
  };

  // Only the frame of the video knows its shape, also of a silent one, and often not before it has loaded.
  let shape = null;
  const report = () => {
    let element = document.fullscreenElement;
    if (!element) { shape = null; return; }
    if (window === top) window.__povFullscreen = element;
    while (element.shadowRoot && element.shadowRoot.fullscreenElement) element = element.shadowRoot.fullscreenElement;
    if (/^(IFRAME|FRAME|OBJECT|EMBED)$/.test(element.tagName)) return;
    const videos = element.localName === 'video' ? [element] : [...element.querySelectorAll('video')];
    const video = videos.find(v => v.videoHeight > 0);
    const ratio = video ? video.videoWidth / video.videoHeight : videos.length ? -1 : 0;
    if (ratio !== shape) send('shape', { ratio: shape = ratio });
  };
  for (const name of ['fullscreenchange', 'loadedmetadata', 'resize']) addEventListener(name, report, true);

  addEventListener('pagehide', () => { if (told) send('gone'); });

  if (!('mediaSession' in navigator) && isSecureContext) {
    window.MediaMetadata = class MediaMetadata {
      constructor(init = {}) {
        this.title = String(init.title || '');
        this.artist = String(init.artist || '');
        this.album = String(init.album || '');
        this.artwork = Array.from(init.artwork || [], a => ({ src: new URL(a.src, document.baseURI).href, sizes: a.sizes || '', type: a.type || '' }));
      }
    };
    const session = {
      playbackState: 'none',
      get metadata() { return meta; },
      set metadata(value) { meta = value; if (media) soon(); },
      setActionHandler(action, handler) {
        if (handler) handlers[action] = handler; else delete handlers[action];
        if (media) soon();
      },
      setPositionState() {},
      setMicrophoneActive() {},
      setCameraActive() {},
    };
    Object.defineProperty(Navigator.prototype, 'mediaSession', { get: () => session, configurable: true, enumerable: true });
  }

  port.onmessage = e => {
    const { action, time } = JSON.parse(e.data);
    if (!media) return;
    const handler = handlers[action];
    if (handler) {
      try { handler(action === 'seekto' ? { action, seekTime: time } : { action }); } catch (error) {}
      // A page may ignore it, but the sound must stop when headphones are unplugged.
      if (action === 'pause') setTimeout(() => { if (on(media)) media.pause(); }, 300);
    } else if (action === 'play') {
      media.play().catch(() => {});
    } else if (action === 'pause') {
      media.pause();
    } else if (action === 'seekto') {
      media.currentTime = time;
    }
  };
})();
"""

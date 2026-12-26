// Prepares the page for a picture that is longer than the screen. Runs beside the script of the extension.
globalThis.__povCapture ??= (() => {
  const root = document.documentElement;
  const view = visualViewport;
  let changed = [];
  let start = null;

  const change = (element, name, value) => {
    changed.push([element, name, element.style.getPropertyValue(name), element.style.getPropertyPriority(name)]);
    element.style.setProperty(name, value, 'important');
  };
  const elements = function* (within) {
    for (const element of within.querySelectorAll('*')) {
      yield element;
      if (element.shadowRoot) yield* elements(element.shadowRoot);
    }
  };

  return {
    measure() {
      // Pov adds this for its address bar.
      const added = root.style.getPropertyPriority('padding-bottom') ? parseFloat(root.style.paddingBottom) || 0 : 0;
      const height = Math.max(root.scrollHeight, document.body?.scrollHeight ?? 0) - added;
      return { x: view.pageLeft, y: view.pageTop, width: view.width, height: view.height, pageHeight: Math.max(height, view.height) };
    },

    // Bars that stay on the screen would be on every part of the picture. A bar at the top stays for the first part.
    hide(area, keepTop) {
      start ??= [scrollX, scrollY];
      for (const element of elements(document)) {
        const { position } = getComputedStyle(element);
        if (position !== 'fixed' && position !== 'sticky') continue;
        const box = element.getBoundingClientRect();
        const left = box.left + scrollX;
        const top = box.top + scrollY;
        // What holds the area itself.
        if (area && left <= area.x + 1 && top <= area.y + 1 && left + box.width >= area.x + area.width - 1 && top + box.height >= area.y + area.height - 1) continue;
        if (position === 'sticky') {
          change(element, 'position', 'relative');
          change(element, 'inset', 'auto');
        } else if (!keepTop || box.top > innerHeight / 2) {
          change(element, 'visibility', 'hidden');
        }
      }
    },

    scroll(x, y) {
      scrollTo({ left: x, top: y, behavior: 'instant' });
    },

    restore() {
      for (const [element, name, value, priority] of changed.reverse()) {
        if (value) element.style.setProperty(name, value, priority);
        else element.style.removeProperty(name);
      }
      changed = [];
      if (start) scrollTo({ left: start[0], top: start[1], behavior: 'instant' });
      start = null;
    },
  };
})();

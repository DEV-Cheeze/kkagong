const segmenter = typeof Intl.Segmenter === 'function' ? new Intl.Segmenter() : null;
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');

export function createSpeechTyper(text, remainder) {
  let frame;

  function cancel() {
    cancelAnimationFrame(frame);
    frame = undefined;
  }

  return {
    cancel,
    show(message, animate = true) {
      cancel();
      if (!animate || reducedMotion.matches || !message) {
        text.textContent = message;
        remainder.textContent = '';
        return;
      }

      const letters = segmenter ? Array.from(segmenter.segment(message), part => part.segment) : Array.from(message);
      const interval = Math.min(43, 1400 / Math.max(1, letters.length - 1));
      const start = performance.now();
      let shown = 0;

      function reveal(now) {
        const count = reducedMotion.matches ? letters.length
          : Math.min(letters.length, 1 + Math.floor(Math.max(0, now - start) / interval));
        if (count !== shown) {
          shown = count;
          text.textContent = letters.slice(0, count).join('');
          remainder.textContent = letters.slice(count).join('');
        }
        frame = shown < letters.length ? requestAnimationFrame(reveal) : undefined;
      }

      reveal(start);
    }
  };
}

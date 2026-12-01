// Timeline motion (TL-18): axis filled up to the reading line, a sticky chip with the current year and ruler,
// entries revealed as they scroll in. With prefers-reduced-motion only the chip and the static fill remain.
import { formatYear } from './years.js';
import { axisFill, lastAtOrAbove } from './timeline-model.js';

const READING_LINE = 0.4; // fraction of the viewport height

export function createTimelineFx({ track, chip, reduceMotion }) {
  const chipYear = chip.querySelector('.reading-chip__year');
  const chipRuler = chip.querySelector('.reading-chip__ruler');
  let entries = [];
  let offsets = null; // entry offsetTop values, rebuilt after layout changes
  let frame = 0;

  const reveal = reduceMotion ? null : new IntersectionObserver((seen) => {
    for (const s of seen) {
      if (!s.isIntersecting) continue;
      s.target.classList.add('is-revealed');
      reveal.unobserve(s.target);
    }
  }, { rootMargin: '0px 0px -8% 0px' });
  if (reveal) document.body.classList.add('fx-reveal');

  function update() {
    frame = 0;
    const box = track.getBoundingClientRect();
    const line = window.innerHeight * READING_LINE;
    track.style.setProperty('--axis-fill', `${axisFill(box.top, box.height, line)}px`);
    if (!entries.length) return;
    offsets ??= entries.map((e) => e.offsetTop);
    const i = lastAtOrAbove(offsets, line - box.top);
    const entry = entries[Math.max(i, 0)];
    // shown only once the track has scrolled under the stuck chip, so it never covers the first year label
    chip.classList.toggle('is-shown', i >= 0 && box.top < chip.getBoundingClientRect().top - 1);
    chipYear.textContent = formatYear(Number(entry.dataset.year));
    chipRuler.textContent = entry.dataset.ruler ? `Thời ${entry.dataset.ruler}` : '';
  }

  function schedule() {
    if (!frame) frame = requestAnimationFrame(update);
  }

  window.addEventListener('scroll', schedule, { passive: true });
  window.addEventListener('resize', () => { offsets = null; schedule(); });
  new ResizeObserver(() => { offsets = null; schedule(); }).observe(track);

  return {
    /** New entries were appended: reveal them in a short cascade and refresh the reading position. */
    added(newEntries) {
      newEntries.forEach((entry, i) => {
        if (reveal) {
          entry.style.setProperty('--reveal-delay', `${Math.min(i, 8) * 45}ms`);
          reveal.observe(entry);
        }
      });
      entries = entries.concat(newEntries);
      offsets = null;
      schedule();
    },
    /** A card is about to be scrolled to: show it at once instead of waiting for the reveal. */
    show(node) {
      const entry = node.closest('.entry');
      if (entry && reveal) {
        entry.classList.add('is-revealed');
        reveal.unobserve(entry);
      }
    },
  };
}

// Timeline motion (TL-18): axis filled up to the reading line, a sticky chip naming the reign(s) in progress
// at that line (hidden between reigns), entries revealed as they scroll in. Also draws each ruler's reign line (sub-timeline) from its card down to the
// position of its reign end, and lights a reign line while one of its cards is hovered or focused. With prefers-reduced-motion only the chip and the static fill remain.
import { formatYear } from './years.js';
import { axisFill, reignsAt, yearToY, yToYear } from './timeline-model.js';

const READING_LINE = 0.4; // fraction of the viewport height

export function createTimelineFx({ track, chip, reduceMotion }) {
  const chipYear = chip.querySelector('.reading-chip__year');
  const chipRuler = chip.querySelector('.reading-chip__ruler');
  let entries = [];
  let points = null; // card boxes [{ year, top, bottom }], rebuilt after layout changes
  let reigns = []; // [{ name, start, end }] of the loaded ruler cards
  let frame = 0;
  const layer = document.createElement('div');
  layer.className = 'reign-layer';
  layer.setAttribute('aria-hidden', 'true');
  track.after(layer);

  /** Reign lines depend on card positions: redrawn whenever the layout changed. */
  function drawReigns() {
    points = entries.map((e) => ({ year: Number(e.dataset.year), top: e.offsetTop, bottom: e.offsetTop + e.offsetHeight }));
    const rulers = entries.filter((e) => e.dataset.reignEnd !== undefined);
    reigns = rulers.map((e) => ({ name: e.querySelector('.card__name').textContent, start: Number(e.dataset.year), end: Number(e.dataset.reignEnd) }));
    layer.style.top = `${track.offsetTop}px`;
    layer.replaceChildren(...rulers.flatMap((e) => {
      const top = e.offsetTop + e.offsetHeight / 2;
      const bottom = yearToY(points, Number(e.dataset.reignEnd));
      if (bottom - top < 2) return [];
      const line = document.createElement('div');
      line.className = 'reign-line';
      line.dataset.reignId = e.dataset.reignId;
      line.style.setProperty('--lane', e.style.getPropertyValue('--lane'));
      line.style.top = `${top}px`;
      line.style.height = `${bottom - top}px`;
      // end of reign, shown only while the reign is highlighted (the start is the ruler card's own year label)
      const label = document.createElement('span');
      label.className = 'reign-line__label';
      label.textContent = `Hết trị vì ${formatYear(Number(e.dataset.reignEnd))}`;
      line.append(label);
      return [line];
    }));
  }

  function lightReign(target, on) {
    const id = target.closest?.('.entry')?.dataset.reignId;
    if (!id) return;
    layer.querySelector(`[data-reign-id="${id}"]`)?.classList.toggle('is-active', on);
    layer.classList.toggle('has-active', on); // other reign lines dim
    track.querySelectorAll(`.entry[data-reign-id="${id}"]`).forEach((e) => e.classList.toggle('is-reign-active', on));
  }
  for (const [type, on] of [['pointerover', true], ['pointerout', false], ['focusin', true], ['focusout', false]]) {
    track.addEventListener(type, (e) => lightReign(e.target, on));
  }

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
    if (!points) drawReigns();
    const year = yToYear(points, line - box.top);
    const inProgress = reignsAt(reigns, year);
    // only inside a reign, and only once the track has scrolled under the stuck chip (never over the first label)
    chip.classList.toggle('is-shown', inProgress.length > 0 && box.top < chip.getBoundingClientRect().top - 1);
    if (!inProgress.length) return;
    chipYear.textContent = formatYear(Math.round(year) || 1); // there is no year 0
    chipRuler.textContent = `Thời ${[...new Set(inProgress.map((r) => r.name))].join(', ')}`; // co-rulers can share a name
  }

  function schedule() {
    if (!frame) frame = requestAnimationFrame(update);
  }

  window.addEventListener('scroll', schedule, { passive: true });
  window.addEventListener('resize', () => { points = null; schedule(); });
  new ResizeObserver(() => { points = null; schedule(); }).observe(track);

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
      points = null;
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

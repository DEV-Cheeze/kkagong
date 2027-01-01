import { cloneLocalized } from './localization.js';

const dragThreshold = 8;
const swipeThreshold = 35;

function mountCarousel(slot, template) {
  const carousel = cloneLocalized(template);
  slot.prepend(carousel);
  const motion = matchMedia('(prefers-reduced-motion: reduce)');
  const viewport = carousel.querySelector('.ad-copy');
  const slides = [...viewport.querySelectorAll('.ad-slide')];
  const announcement = carousel.querySelector('[data-ad-announcement]');
  const canSwipe = slides.length > 1;
  let selected = 0;
  let drag;
  let suppressClick = false;

  function select(index) {
    if (index === selected) return;
    const previous = slides[selected];
    const moveFocus = previous.contains(document.activeElement);
    previous.inert = true;
    selected = index;
    const slide = slides[selected];
    slide.inert = false;
    if (moveFocus) slide.focus({ preventScroll: true });
    else announcement.textContent = slide.querySelector('.ad-title').textContent;
  }

  function scrollToSlide(index, behavior = motion.matches ? 'instant' : 'smooth') {
    const target = Math.max(0, Math.min(slides.length - 1, index));
    viewport.scrollTo({ left: target * viewport.clientWidth, behavior });
  }

  function finishDrag(event) {
    if (drag?.id !== event.pointerId) return;
    const completed = drag;
    drag = null;
    if (!completed.moved) return;
    delete viewport.dataset.dragging;
    const distance = completed.startX - event.clientX;
    const direction = event.type === 'pointerup' && Math.abs(distance) >= swipeThreshold ? Math.sign(distance) : 0;
    scrollToSlide(completed.index + direction);
  }

  viewport.toggleAttribute('data-swipe', canSwipe);
  slides.forEach((slide, index) => {
    slide.inert = index !== selected;
    if (slide.dataset.adTarget) {
      slide.addEventListener('click', () => document.getElementById(slide.dataset.adTarget).click());
    }
  });

  viewport.addEventListener('scroll', () => {
    if (!canSwipe || drag?.moved || !viewport.clientWidth) return;
    select(Math.min(slides.length - 1, Math.round(viewport.scrollLeft / viewport.clientWidth)));
  }, { passive: true });
  viewport.addEventListener('keydown', event => {
    if (!canSwipe || event.altKey || event.ctrlKey || event.metaKey
      || (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight')) return;
    event.preventDefault();
    event.stopPropagation();
    scrollToSlide(selected + (event.key === 'ArrowLeft' ? -1 : 1));
  });
  viewport.addEventListener('pointerdown', event => {
    suppressClick = false;
    if (!canSwipe || event.pointerType !== 'mouse' || event.button !== 0) return;
    drag = { id: event.pointerId, index: selected, startX: event.clientX, startScroll: viewport.scrollLeft, moved: false };
  });
  window.addEventListener('pointermove', event => {
    if (drag?.id !== event.pointerId) return;
    if (!event.buttons) {
      finishDrag(event);
      return;
    }
    const distance = drag.startX - event.clientX;
    if (!drag.moved) {
      if (Math.abs(distance) < dragThreshold) return;
      drag.moved = true;
      suppressClick = true;
      viewport.dataset.dragging = '';
    }
    viewport.scrollLeft = drag.startScroll + distance;
  });
  window.addEventListener('pointerup', finishDrag);
  window.addEventListener('pointercancel', finishDrag);
  viewport.addEventListener('dragstart', event => event.preventDefault());
  viewport.addEventListener('click', event => {
    if (!suppressClick || !event.detail) return;
    suppressClick = false;
    event.preventDefault();
    event.stopPropagation();
  }, { capture: true });

  const sizeObserver = new ResizeObserver(() => scrollToSlide(selected, 'instant'));
  sizeObserver.observe(viewport);

  return visible => {
    const hidden = !visible || slides.length === 0;
    if (carousel.hidden !== hidden) carousel.hidden = hidden;
  };
}

export function attachAdCarousel() {
  const get = id => document.getElementById(id);
  const template = get('ad-carousel-template');
  const showRoomAd = mountCarousel(get('room-status'), template);
  const showBulletinAd = mountCarousel(get('bulletin-ad-slot'), template);

  return {
    setVisible({ room, bulletin }) {
      showRoomAd(room);
      showBulletinAd(bulletin);
    }
  };
}

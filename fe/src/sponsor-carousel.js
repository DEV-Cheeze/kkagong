import { cloneLocalized } from './localization.js';

const dragThreshold = 8;
const swipeThreshold = 35;
const autoplayDelay = 10_000;

function mountCarousel(slot, template) {
  const carousel = cloneLocalized(template);
  slot.prepend(carousel);
  const motion = matchMedia('(prefers-reduced-motion: reduce)');
  const hover = matchMedia('(hover: hover)');
  const viewport = carousel.querySelector('.sponsor-copy');
  const slides = [...viewport.querySelectorAll('.sponsor-slide')];
  const announcement = carousel.querySelector('[data-sponsor-announcement]');
  const canSwipe = slides.length > 1;
  let selected = 0;
  let drag;
  let suppressClick = false;
  let onScreen = false;
  let autoplayTimer;
  let autoplayTarget;

  function select(index) {
    if (index === selected) return;
    const previous = slides[selected];
    const moveFocus = previous.contains(document.activeElement);
    previous.inert = true;
    selected = index;
    const slide = slides[selected];
    slide.inert = false;
    if (moveFocus) slide.focus({ preventScroll: true });
    else if (autoplayTarget === undefined) announcement.textContent = slide.querySelector('.sponsor-title').textContent;
    if (selected === autoplayTarget) autoplayTarget = undefined;
    restartAutoplay();
  }

  function scrollToSlide(index, behavior = motion.matches ? 'instant' : 'smooth') {
    const target = Math.max(0, Math.min(slides.length - 1, index));
    viewport.scrollTo({ left: target * viewport.clientWidth, behavior });
  }

  function canAutoplay() {
    return canSwipe && onScreen && !document.hidden && !drag && viewport.clientWidth > 0
      && !carousel.closest('[inert]') && !carousel.contains(document.activeElement)
      && !(hover.matches && carousel.matches(':hover'));
  }

  function restartAutoplay() {
    clearTimeout(autoplayTimer);
    if (!canAutoplay()) return;
    autoplayTimer = setTimeout(() => {
      if (!canAutoplay()) return;
      autoplayTarget = (selected + 1) % slides.length;
      scrollToSlide(autoplayTarget);
      restartAutoplay();
    }, autoplayDelay);
  }

  function finishDrag(event) {
    if (drag?.id !== event.pointerId) return;
    const completed = drag;
    drag = null;
    restartAutoplay();
    if (!completed.moved) return;
    delete viewport.dataset.dragging;
    const distance = completed.startX - event.clientX;
    const direction = event.type === 'pointerup' && Math.abs(distance) >= swipeThreshold ? Math.sign(distance) : 0;
    scrollToSlide(completed.index + direction);
  }

  viewport.toggleAttribute('data-swipe', canSwipe);
  slides.forEach((slide, index) => {
    slide.inert = index !== selected;
    if (slide.dataset.sponsorTarget) {
      slide.addEventListener('click', () => document.getElementById(slide.dataset.sponsorTarget).click());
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
    autoplayTarget = undefined;
    scrollToSlide(selected + (event.key === 'ArrowLeft' ? -1 : 1));
  });
  viewport.addEventListener('pointerdown', event => {
    suppressClick = false;
    autoplayTarget = undefined;
    if (canSwipe && event.pointerType === 'mouse' && event.button === 0) {
      drag = { id: event.pointerId, index: selected, startX: event.clientX, startScroll: viewport.scrollLeft, moved: false };
    }
    restartAutoplay();
  });
  viewport.addEventListener('wheel', () => { autoplayTarget = undefined; }, { passive: true });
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

  if (canSwipe) {
    const visibilityObserver = new IntersectionObserver(([entry]) => {
      onScreen = entry.isIntersecting;
      restartAutoplay();
    });
    visibilityObserver.observe(carousel);
    // The bulletin and the café controls can be inert while still in the layout.
    const inertObserver = new MutationObserver(restartAutoplay);
    for (const selector of ['.stage', '.room-flyout']) {
      const container = carousel.closest(selector);
      if (container) inertObserver.observe(container, { attributeFilter: ['inert'] });
    }
    carousel.addEventListener('pointerenter', restartAutoplay);
    carousel.addEventListener('pointerleave', restartAutoplay);
    carousel.addEventListener('focusin', restartAutoplay);
    carousel.addEventListener('focusout', () => queueMicrotask(restartAutoplay));
    document.addEventListener('visibilitychange', restartAutoplay);
  }

  return visible => {
    const hidden = !visible || slides.length === 0;
    if (carousel.hidden !== hidden) carousel.hidden = hidden;
  };
}

export function attachSponsorCarousel() {
  const get = id => document.getElementById(id);
  const template = get('sponsor-carousel-template');
  const showRoomBanner = mountCarousel(get('room-status'), template);
  const showBulletinBanner = mountCarousel(get('bulletin-sponsor-slot'), template);

  return {
    setVisible({ room, bulletin }) {
      showRoomBanner(room);
      showBulletinBanner(bulletin);
    }
  };
}

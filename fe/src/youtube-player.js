import { getLanguage, setAttribute, setText, t } from './localization.js';
const videoHosts = new Set(['youtube.com', 'www.youtube.com', 'm.youtube.com', 'music.youtube.com', 'www.youtube-nocookie.com']);
const videoIdPattern = /^[A-Za-z0-9_-]{11}$/;
const playlistIdPattern = /^[A-Za-z0-9_-]{2,128}$/;
const playbackErrors = {
  2: '유튜브 링크를 다시 확인해 주세요.',
  5: '이 브라우저에서 영상을 재생하지 못했어요.',
  100: '영상이 삭제되었거나 비공개 상태예요.',
  101: '영상 게시자가 사이트 내 재생을 허용하지 않았어요.',
  150: '영상 게시자가 사이트 내 재생을 허용하지 않았어요.',
  153: '유튜브에서 사이트 연결을 확인하지 못했어요.'
};
const arrows = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] };
const apiRequests = new WeakMap();
const visibilityPauseMessage = '유튜브 플레이어가 화면에 보이지 않아 일시정지됐어요.';
const floatingErrorMessage = '작은 창을 열지 못했어요. 브라우저에서 화면 속 화면을 허용해 주세요.';

function startSeconds(value) {
  if (!value) return 0;
  if (/^\d{1,8}$/.test(value)) return Number(value);
  const time = /^(?:(\d{1,4})h)?(?:(\d{1,4})m)?(?:(\d{1,4})s)?$/.exec(value);
  return time ? Number(time[1] ?? 0) * 3600 + Number(time[2] ?? 0) * 60 + Number(time[3] ?? 0) : 0;
}

export function parseYouTubeLink(input) {
  const trimmed = input.trim();
  let url;
  try {
    url = new URL(/^[a-z][a-z\d+.-]*:/i.test(trimmed) ? trimmed : 'https://' + trimmed);
  } catch {
    return null;
  }
  if (!['https:', 'http:'].includes(url.protocol) || url.username || url.password || url.port) return null;
  const short = url.hostname === 'youtu.be';
  if (!short && !videoHosts.has(url.hostname)) return null;
  const [route, id] = url.pathname.split('/').filter(Boolean);
  const video = short ? route : route === 'watch' ? url.searchParams.get('v')
    : ['shorts', 'live', 'embed'].includes(route) && id !== 'videoseries' ? id : null;
  const list = url.searchParams.get('list');
  if (video && !videoIdPattern.test(video)) return null;
  const playlist = list && playlistIdPattern.test(list) ? list : null;
  if (!video && !(playlist && ['playlist', 'embed', 'watch'].includes(route))) return null;
  const start = startSeconds(url.searchParams.get('start') ?? url.searchParams.get('t'));
  const watch = new URL(video ? '/watch' : '/playlist', 'https://www.youtube.com');
  if (video) watch.searchParams.set('v', video);
  if (playlist) watch.searchParams.set('list', playlist);
  if (start && video) watch.searchParams.set('t', start);
  return { video, playlist, start, watch: watch.href };
}

function embedURL({ video, playlist, start }) {
  const url = new URL(video ? '/embed/' + video : '/embed', 'https://www.youtube-nocookie.com');
  url.search = new URLSearchParams({ enablejsapi: '1', origin: location.origin, playsinline: '1', hl: 'ko' });
  if (playlist) {
    url.searchParams.set('listType', 'playlist');
    url.searchParams.set('list', playlist);
  }
  if (start && video) url.searchParams.set('start', start);
  url.searchParams.set('hl', getLanguage());
  return url.href;
}

function loadPlayerAPI(view) {
  if (view.YT?.Player) return Promise.resolve(view.YT);
  if (!apiRequests.has(view)) {
    const request = new Promise((resolve, reject) => {
      const script = view.document.createElement('script');
      const previous = view.onYouTubeIframeAPIReady;
      const fail = () => {
        window.clearTimeout(timeout);
        if (view.onYouTubeIframeAPIReady === ready) view.onYouTubeIframeAPIReady = previous;
        script.remove();
        reject(new Error('YouTube player API unavailable'));
      };
      const ready = () => {
        if (!view.YT?.Player) return;
        window.clearTimeout(timeout);
        view.onYouTubeIframeAPIReady = previous;
        resolve(view.YT);
        previous?.();
      };
      const timeout = window.setTimeout(fail, 12000);
      view.onYouTubeIframeAPIReady = ready;
      script.src = 'https://www.youtube.com/iframe_api';
      script.async = true;
      script.referrerPolicy = 'strict-origin-when-cross-origin';
      script.addEventListener('error', fail, { once: true });
      view.document.head.append(script);
    }).catch(error => {
      apiRequests.delete(view);
      throw error;
    });
    apiRequests.set(view, request);
  }
  return apiRequests.get(view);
}

function prepareFloatingDocument(view) {
  const page = view.document;
  // Initialize the blank window from this page so the iframe can identify its real host.
  page.open();
  page.write('<!doctype html><html lang="' + getLanguage() + '"><head><meta charset="utf-8"><meta name="referrer" content="strict-origin-when-cross-origin"><title>' + t('까공 유튜브 플레이어') + '</title></head><body class="youtube-floating-page"></body></html>');
  page.close();
  for (const stylesheet of ['styles.css', 'room-tools.css']) {
    const link = page.createElement('link');
    link.rel = 'stylesheet';
    link.href = new URL(stylesheet, import.meta.url).href;
    page.head.append(link);
  }
  const icons = document.querySelector('.sprite-icons');
  if (icons) page.body.append(page.importNode(icons, true));
}

const clamp = (value, min, max) => Math.max(min, Math.min(max, value));

export function attachYouTubePlayer({ preferences, persist, getDistance, onOpen, onClose, onPlaybackChange }) {
  const get = id => document.getElementById(id);
  const form = get('youtube-link-form');
  const input = get('youtube-link');
  const feedback = get('youtube-link-feedback');
  const dock = get('youtube-dock');
  const moveButton = get('youtube-drag');
  const video = get('youtube-video');
  const options = get('youtube-options');
  const optionsToggle = get('youtube-options-toggle');
  const play = get('youtube-play');
  const pause = get('youtube-pause');
  const volume = get('youtube-volume');
  const volumeLevel = get('youtube-volume-level');
  const status = get('youtube-status');
  const watch = get('youtube-watch');
  const resetPosition = get('youtube-reset-position');
  const floatButton = get('youtube-float');
  const floatStart = get('youtube-float-start');
  const externalStart = get('youtube-external-start');
  const inlineParent = dock.parentNode;
  const inlineNext = dock.nextSibling;
  const pictureInPicture = window.top === window ? window.documentPictureInPicture : null;
  let floating;
  let requestingWindow = false;
  let player;
  let selection;
  let revision = 0;
  let ready = false;
  let playing = false;
  let lastVolume = -1;
  let distanceTimer = 0;
  let readyTimer = 0;
  let playbackTimer = 0;
  let visibilityNoticePending = false;
  let hovered = false;
  let pinned = false;
  let drag;

  floatButton.hidden = floatStart.hidden = !pictureInPicture;

  function showExternalLink(next) {
    externalStart.hidden = !next;
    if (next) externalStart.href = next.watch;
    else externalStart.removeAttribute('href');
  }

  function setOptions(expanded) {
    options.hidden = !expanded;
    optionsToggle.setAttribute('aria-expanded', String(expanded));
  }

  function setStatus(message, reveal = false) {
    setText(status, message);
    status.hidden = !message;
    if (reveal && !dock.hidden) {
      pinned = true;
      setOptions(true);
    }
  }

  function usableRange() {
    const rect = dock.getBoundingClientRect();
    const viewport = document.documentElement;
    return {
      rect, minX: viewport.clientWidth >= rect.width + 16 ? 8 : 0, minY: viewport.clientHeight >= rect.height + 16 ? 8 : 0,
      maxX: Math.max(0, viewport.clientWidth - rect.width - 8),
      maxY: Math.max(0, viewport.clientHeight - rect.height - 8),
      height: viewport.clientHeight
    };
  }

  function position(x, y, range = usableRange()) {
    const left = clamp(Math.round(x), range.minX, range.maxX);
    const top = clamp(Math.round(y), range.minY, range.maxY);
    dock.style.setProperty('--youtube-left', `${left}px`);
    dock.style.setProperty('--youtube-top', `${top}px`);
    const above = top - range.minY;
    const below = range.height - top - range.rect.height - range.minY;
    options.dataset.placement = above >= 148 || above >= below ? 'above' : 'below';
    const space = options.dataset.placement === 'above' ? above : below;
    dock.style.setProperty('--youtube-options-space', `${Math.max(0, space)}px`);
    return [left, top];
  }

  function savePosition(x, y) {
    const range = usableRange();
    const [left, top] = position(x, y, range);
    preferences.youtubePosition = {
      x: (left - range.minX) / Math.max(1, range.maxX - range.minX),
      y: (top - range.minY) / Math.max(1, range.maxY - range.minY)
    };
    resetPosition.hidden = false;
    persist();
  }

  function restorePosition() {
    if (dock.hidden || floating) return;
    const range = usableRange();
    const saved = preferences.youtubePosition;
    const bottomGap = document.documentElement.clientWidth <= 660 ? 112 : 6;
    position(saved ? range.minX + saved.x * (range.maxX - range.minX) : range.maxX - 6,
      saved ? range.minY + saved.y * (range.maxY - range.minY) : range.maxY - bottomGap, range);
    resetPosition.hidden = !saved;
  }

  function playerVisible() {
    const page = dock.ownerDocument;
    if (dock.hidden || page.hidden) return false;
    const { left, top, right, bottom } = video.getBoundingClientRect();
    const viewport = page.documentElement;
    const width = Math.min(right, viewport.clientWidth) - Math.max(0, left);
    const height = Math.min(bottom, viewport.clientHeight) - Math.max(0, top);
    return width > 0 && height > 0 && width * height > (right - left) * (bottom - top) / 2;
  }

  function applyVolume() {
    if (!ready) return;
    const distance = preferences.spatial ? getDistance() : 0;
    const separation = Number.isFinite(distance) ? Math.max(0, distance - 2.5) : 0;
    const level = Math.round(preferences.volume / (1 + separation * .09));
    if (level === lastVolume) return;
    lastVolume = level;
    player.setVolume(level);
  }

  function followSeat() {
    const follow = ready && playing && preferences.spatial && !dock.ownerDocument.hidden;
    if (follow && !distanceTimer) distanceTimer = window.setInterval(applyVolume, 160);
    if (!follow && distanceTimer) {
      window.clearInterval(distanceTimer);
      distanceTimer = 0;
    }
  }

  function syncButtons() {
    play.disabled = !ready || playing;
    play.setAttribute('aria-pressed', String(playing));
    pause.disabled = !ready || !playing;
    volume.disabled = !ready;
    floatButton.disabled = requestingWindow || (!floating && !ready);
    floatStart.disabled = requestingWindow;
    followSeat();
    onPlaybackChange?.(playing);
  }

  function cancelPlaybackWait() {
    window.clearTimeout(playbackTimer);
    playbackTimer = 0;
  }

  function waitForPlayback() {
    if (playbackTimer) return;
    setStatus('영상 재생을 준비하고 있어요…');
    playbackTimer = window.setTimeout(() => {
      playbackTimer = 0;
      setStatus('영상 재생이 지연되고 있어요. 아래 링크에서 영상을 열 수 있어요.', true);
    }, 12000);
  }

  function pauseForVisibility() {
    visibilityNoticePending = true;
    cancelPlaybackWait();
    playing = false;
    player.pauseVideo();
  }

  function handlePlayerVisibility() {
    if (!playerVisible()) {
      if (ready && (playing || playbackTimer)) {
        pauseForVisibility();
        syncButtons();
        return;
      }
    } else if (visibilityNoticePending) {
      visibilityNoticePending = false;
      setStatus(visibilityPauseMessage, true);
    }
    followSeat();
  }

  function clearPlayer() {
    revision++;
    window.clearTimeout(readyTimer);
    cancelPlaybackWait();
    visibilityNoticePending = false;
    ready = playing = false;
    lastVolume = -1;
    syncButtons();
    player?.destroy();
    player = undefined;
    selection = undefined;
    video.replaceChildren();
  }

  function close() {
    if (dock.hidden) return;
    clearPlayer();
    dock.hidden = true;
    if (floating) {
      const view = floating;
      returnToPage();
      view.close();
    }
  }

  function start() {
    if (!ready || !playerVisible()) return;
    applyVolume();
    waitForPlayback();
    player.playVideo();
  }

  async function mount(next, playWhenReady, expandOptions = false) {
    clearPlayer();
    const version = revision;
    const page = dock.ownerDocument;
    const view = floating ?? window;
    selection = next;
    pinned = expandOptions;
    hovered = false;
    setOptions(expandOptions);
    setStatus('유튜브 연결 중…');
    watch.href = next.watch;
    const frame = page.createElement('iframe');
    setAttribute(frame, 'title', 'YouTube 동영상 플레이어');
    frame.width = frame.height = '200';
    frame.allow = 'autoplay; encrypted-media; picture-in-picture';
    frame.allowFullscreen = !floating;
    frame.referrerPolicy = 'strict-origin-when-cross-origin';
    frame.src = embedURL(next);
    video.inert = true;
    dock.hidden = false;
    restorePosition();
    video.append(frame);
    readyTimer = window.setTimeout(() => {
      setStatus('플레이어 연결이 지연되고 있어요. 아래 링크에서 영상을 열 수 있어요.', true);
    }, 15000);
    try {
      const api = await loadPlayerAPI(view);
      if (version !== revision) return;
      player = new api.Player(frame, {
        events: {
          onReady(event) {
            if (version !== revision) return;
            window.clearTimeout(readyTimer);
            player = event.target;
            ready = true;
            video.inert = false;
            setStatus('');
            syncButtons();
            if (playWhenReady) start();
          },
          onStateChange(event) {
            if (version !== revision) return;
            const state = event.data;
            playing = state === 1 || state === 3;
            if (playing && !playerVisible()) {
              pauseForVisibility();
            } else if (state === 1) {
              cancelPlaybackWait();
              setStatus('');
              applyVolume();
            } else if (state === 3) {
              waitForPlayback();
            } else if (playbackTimer && (state === 2 || state === 0)) {
              cancelPlaybackWait();
              setStatus('');
            }
            syncButtons();
          },
          onAutoplayBlocked() {
            if (version !== revision) return;
            cancelPlaybackWait();
            playing = false;
            syncButtons();
            setStatus('플레이어의 재생 버튼을 눌러 주세요.', true);
          },
          onError(event) {
            if (version !== revision) return;
            window.clearTimeout(readyTimer);
            cancelPlaybackWait();
            playing = false;
            syncButtons();
            setStatus(playbackErrors[event.data] ?? '유튜브 영상을 재생하지 못했어요.', true);
          }
        }
      });
    } catch {
      if (version !== revision) return;
      window.clearTimeout(readyTimer);
      setStatus('플레이어를 불러오지 못했어요. 아래 링크에서 영상을 열 수 있어요.', true);
    }
  }

  function open(next) {
    if (next.watch === selection?.watch && ready) start();
    else mount(next, true);
    onOpen();
    if (floating) floating.focus();
    else moveButton.focus({ preventScroll: true });
  }

  function playbackPosition() {
    if (!ready) return selection;
    const url = player.getVideoUrl?.();
    const currentVideo = url ? parseYouTubeLink(url)?.video : null;
    const position = player.getCurrentTime?.();
    const start = Number.isFinite(position) && position >= 0 ? Math.floor(position) : selection.start;
    return { ...selection, video: currentVideo ?? selection.video, start };
  }

  function returnToPage() {
    floating = null;
    dock.classList.remove('is-floating');
    moveButton.disabled = false;
    setAttribute(floatButton, 'aria-label', '작은 창으로 보기');
    setAttribute(floatButton, 'title', '작은 창으로 보기');
    inlineParent.insertBefore(dock, inlineNext);
    syncButtons();
  }

  async function showFloating(next = null) {
    if (floating) {
      if (next) open(next);
      else {
        window.focus();
        floating.close();
      }
      return;
    }
    if (!pictureInPicture || requestingWindow || (!next && !ready)) return;
    requestingWindow = true;
    syncButtons();
    const version = revision;
    const resume = Boolean(next || playing || playbackTimer);
    let view;
    let position;
    try {
      view = await pictureInPicture.requestWindow({ width: 264, height: 370 });
      if (version !== revision || (!next && dock.hidden)) {
        view.close();
        return;
      }
      prepareFloatingDocument(view);
      position = next ?? playbackPosition();
      clearPlayer();
      floating = view;
      drag = undefined;
      dock.classList.remove('is-dragging');
      dock.classList.add('is-floating');
      moveButton.disabled = true;
      resetPosition.hidden = true;
      setAttribute(floatButton, 'aria-label', '까공 탭으로');
      setAttribute(floatButton, 'title', '까공 탭으로');
      view.document.body.append(dock);
      view.document.addEventListener('visibilitychange', handlePlayerVisibility);
      view.document.addEventListener('scroll', handlePlayerVisibility, { passive: true });
      view.addEventListener('resize', handlePlayerVisibility);
      view.addEventListener('pagehide', () => {
        if (floating !== view) return;
        const position = playbackPosition();
        const keepPlaying = playing && !document.hidden;
        clearPlayer();
        returnToPage();
        if (position) mount(position, keepPlaying, true);
      }, { once: true });
      mount(position, resume, true);
      if (next) onOpen();
    } catch {
      if (view && floating === view) {
        clearPlayer();
        returnToPage();
        if (position) mount(position, false, true);
      }
      view?.close();
      if (next) {
        setText(feedback, floatingErrorMessage);
        feedback.hidden = false;
        showExternalLink(next);
      } else setStatus(floatingErrorMessage, true);
    } finally {
      requestingWindow = false;
      syncButtons();
    }
  }

  input.value = preferences.youtubeLink;
  if (!pictureInPicture) showExternalLink(parseYouTubeLink(input.value));
  volume.value = preferences.volume;
  volumeLevel.value = preferences.volume + '%';
  form.addEventListener('submit', event => {
    event.preventDefault();
    const next = parseYouTubeLink(input.value);
    feedback.hidden = Boolean(next);
    if (!next) {
      setText(feedback, '유튜브 동영상 또는 재생목록 링크를 입력해 주세요.');
      input.setAttribute('aria-invalid', 'true');
      input.focus();
      return;
    }
    input.removeAttribute('aria-invalid');
    preferences.youtubeLink = input.value = next.watch;
    persist();
    if (event.submitter === floatStart) showFloating(next);
    else open(next);
  });
  input.addEventListener('input', () => {
    input.removeAttribute('aria-invalid');
    feedback.hidden = true;
    if (!pictureInPicture || !externalStart.hidden) showExternalLink(parseYouTubeLink(input.value));
  });
  volume.addEventListener('input', () => {
    preferences.volume = Number(volume.value);
    volumeLevel.value = preferences.volume + '%';
    if (preferences.volume > 0 && player?.isMuted()) player.unMute();
    applyVolume();
    persist();
  });
  play.addEventListener('click', start);
  pause.addEventListener('click', () => player?.pauseVideo());
  dock.addEventListener('pointerenter', event => {
    if (event.pointerType === 'touch') return;
    hovered = true;
    setOptions(true);
  });
  dock.addEventListener('pointerleave', () => {
    hovered = false;
    if (!pinned && !options.contains(document.activeElement)) setOptions(false);
  });
  dock.addEventListener('focusout', event => {
    if (!dock.contains(event.relatedTarget) && !pinned && !hovered) setOptions(false);
  });
  optionsToggle.addEventListener('click', () => {
    pinned = options.hidden;
    setOptions(pinned);
  });
  dock.addEventListener('keydown', event => {
    if (event.key !== 'Escape' || options.hidden) return;
    event.stopPropagation();
    pinned = false;
    setOptions(false);
    optionsToggle.focus();
  });
  get('youtube-close').addEventListener('click', () => {
    close();
    onClose();
  });
  floatButton.addEventListener('click', () => showFloating());
  resetPosition.addEventListener('click', () => {
    preferences.youtubePosition = null;
    restorePosition();
    persist();
    moveButton.focus();
  });
  moveButton.addEventListener('pointerdown', event => {
    if (!event.isPrimary || event.button !== 0) return;
    const { left, top } = dock.getBoundingClientRect();
    drag = { id: event.pointerId, x: event.clientX, y: event.clientY, left, top, moved: false };
    moveButton.setPointerCapture(event.pointerId);
  });
  moveButton.addEventListener('pointermove', event => {
    if (!drag || event.pointerId !== drag.id) return;
    const dx = event.clientX - drag.x;
    const dy = event.clientY - drag.y;
    if (!drag.moved && Math.hypot(dx, dy) < 4) return;
    drag.moved = true;
    dock.classList.add('is-dragging');
    position(drag.left + dx, drag.top + dy);
  });
  moveButton.addEventListener('lostpointercapture', () => {
    if (drag?.moved) {
      const { left, top } = dock.getBoundingClientRect();
      savePosition(left, top);
    }
    drag = undefined;
    dock.classList.remove('is-dragging');
  });
  moveButton.addEventListener('keydown', event => {
    const direction = arrows[event.key];
    if (!direction) return;
    event.preventDefault();
    event.stopPropagation();
    const step = event.shiftKey ? 36 : 12;
    const { left, top } = dock.getBoundingClientRect();
    savePosition(left + direction[0] * step, top + direction[1] * step);
  });
  window.addEventListener('resize', restorePosition);
  window.addEventListener('pagehide', () => {
    if (floating) close();
  });
  document.addEventListener('visibilitychange', handlePlayerVisibility);
  return {
    close,
    setSpatial() {
      applyVolume();
      followSeat();
    }
  };
}

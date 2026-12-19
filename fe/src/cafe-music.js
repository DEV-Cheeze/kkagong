import { setText } from './localization.js';
import { cafeTracks } from './sound-catalog.js';
import { attachMusicOutput, showMusicPlayKey } from './local-music.js';

const trackIndices = cafeTracks.map((_, index) => index);
const fadeInSeconds = 1.35;
const fadeOutSeconds = 1.6;
const skipFadeMilliseconds = 420;
const trackGapMilliseconds = 240;

function fadeCurve(progress) {
  const amount = Math.max(0, Math.min(1, progress));
  return amount * amount * (3 - 2 * amount);
}

function shuffle(indices) {
  const result = [...indices];
  for (let index = result.length - 1; index > 0; index--) {
    const swap = Math.floor(Math.random() * (index + 1));
    [result[index], result[swap]] = [result[swap], result[index]];
  }
  return result;
}

function nextShuffleRound(previous) {
  const order = shuffle(trackIndices);
  if (order.length > 1 && order[0] === previous) {
    const swap = 1 + Math.floor(Math.random() * (order.length - 1));
    [order[0], order[swap]] = [order[swap], order[0]];
  }
  return order;
}

export function attachCafeMusic({ preferences, persist, mixer, getDistance, onPlay, onPlaybackChange, onSettings }) {
  const media = document.getElementById('cafe-music-audio');
  const focusScreen = document.getElementById('timer-focus-screen');
  const focusPanel = document.getElementById('focus-audio');
  const focusTrack = focusPanel.querySelector('.focus-track');
  const progress = document.getElementById('focus-music-progress');
  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
  const views = ['cafe-music-', 'focus-music-'].map(prefix => {
    const get = name => document.getElementById(prefix + name);
    return {
      title: get('title'), author: get('author'), play: get('play'),
      previous: get('previous'), next: get('next'), volume: get('volume'), level: get('level'),
      shuffle: get('shuffle'), spatial: get('spatial'), feedback: get('feedback')
    };
  });
  const output = attachMusicOutput({
    media, mixer, getDistance, getVolume: () => preferences.cafeVolume, isSpatial: () => preferences.cafeSpatial
  });
  let order = preferences.cafeShuffle ? nextShuffleRound() : [];
  let cursor = 0;
  let trackIndex = order[0] ?? 0;
  let playRequested = false;
  let revision = 0;
  let fadeInAt = 0;
  let fadeTimer = 0;
  let transitionTimer = 0;
  let transition;
  let trackAnimations = [];

  function showFeedback(message) {
    for (const { feedback } of views) {
      setText(feedback, message);
      feedback.hidden = !message;
    }
  }

  function showPlayback() {
    for (const { play } of views) showMusicPlayKey(play, playRequested);
    onPlaybackChange?.(playRequested);
  }

  function trackFade() {
    const time = media.currentTime;
    const fadeIn = fadeCurve((time - fadeInAt) / fadeInSeconds);
    const fadeOut = Number.isFinite(media.duration) ? fadeCurve((media.duration - time) / fadeOutSeconds) : 1;
    return Math.min(fadeIn, fadeOut);
  }

  function updateFade() {
    if (!playRequested) return;
    if (!transition) {
      output.setFade(trackFade());
      return;
    }
    const remaining = transition.startedAt === null ? 0
      : 1 - (performance.now() - transition.startedAt) / skipFadeMilliseconds;
    output.setFade(transition.from * fadeCurve(remaining));
  }

  function setTrack(index) {
    const changed = trackIndex !== index;
    trackIndex = index;
    const track = cafeTracks[index];
    for (const { title, author } of views) {
      title.textContent = track.title;
      author.textContent = track.author;
    }
    media.src = new URL('./assets/music/' + track.id + '.mp3', import.meta.url).href;
    progress.value = 0;
    showFeedback('');
    if (changed) animateTrackChange();
  }

  function animateTrackChange() {
    for (const animation of trackAnimations) animation.cancel();
    trackAnimations = [];
    if (reducedMotion.matches || document.hidden || !focusScreen.open ||
        focusScreen.hasAttribute('data-closing') || focusPanel.inert) return;

    const timing = { duration: 240, easing: 'cubic-bezier(.2, .7, .3, 1)' };
    trackAnimations = [
      focusTrack.animate([{ opacity: .24, transform: 'translateX(4px)' }, { opacity: 1, transform: 'none' }], timing),
      progress.animate([{ opacity: .3, transform: 'translateX(4px)' }, { opacity: 1, transform: 'none' }], timing)
    ];
  }

  function pause() {
    revision++;
    playRequested = false;
    const queuedTrack = transition?.index;
    transition = undefined;
    window.clearTimeout(transitionTimer);
    window.clearInterval(fadeTimer);
    fadeTimer = 0;
    media.pause();
    if (queuedTrack !== undefined) setTrack(queuedTrack);
    showPlayback();
  }

  async function start(fromBeginning = false) {
    const attempt = ++revision;
    playRequested = true;
    showPlayback();
    showFeedback('');
    onPlay();
    try {
      if (media.error) media.load();
      fadeInAt = fromBeginning || media.ended ? 0 : media.currentTime;
      output.setFade(0);
      const playback = media.play();
      output.setSpatial();
      if (!fadeTimer) fadeTimer = window.setInterval(updateFade, 35);
      await playback;
    } catch (error) {
      if (attempt !== revision) return;
      pause();
      showFeedback(error.name === 'NotAllowedError' ? '재생 버튼을 다시 눌러 주세요.'
        : '곡을 재생하지 못했어요. 다시 재생하거나 다음 곡으로 이동해 주세요.');
    }
  }

  function waitForNextTrack() {
    if (!transition || transition.startedAt === null) return;
    window.clearTimeout(transitionTimer);
    transition.startedAt = null;
    output.setFade(0);
    media.pause();
    transitionTimer = window.setTimeout(() => {
      const { index } = transition;
      transition = undefined;
      setTrack(index);
      start(true);
    }, trackGapMilliseconds);
  }

  function move(step) {
    const current = transition?.index ?? trackIndex;
    let index;
    if (preferences.cafeShuffle) {
      if (step === 1 && cursor === order.length - 1) order.push(...nextShuffleRound(current));
      cursor = (cursor + step + order.length) % order.length;
      index = order[cursor];
    } else {
      index = (current + step + cafeTracks.length) % cafeTracks.length;
    }
    if (!playRequested) {
      setTrack(index);
    } else if (transition) {
      transition.index = index;
    } else {
      revision++;
      transition = { index, from: trackFade(), startedAt: performance.now() };
      if (media.ended || media.paused || transition.from === 0) waitForNextTrack();
      else transitionTimer = window.setTimeout(waitForNextTrack, skipFadeMilliseconds);
    }
  }

  function updateProgress() {
    const { currentTime, duration } = media;
    progress.value = Number.isFinite(duration) && duration > 0 ? Math.min(1, currentTime / duration) : 0;
  }

  media.addEventListener('timeupdate', () => {
    updateFade();
    updateProgress();
  });
  for (const event of ['durationchange', 'emptied']) media.addEventListener(event, updateProgress);
  media.addEventListener('playing', () => focusPanel.setAttribute('data-music-playing', ''));
  for (const event of ['waiting', 'pause', 'ended', 'emptied', 'error']) {
    media.addEventListener(event, () => focusPanel.removeAttribute('data-music-playing'));
  }
  media.addEventListener('ended', () => {
    if (!playRequested || !media.ended) return;
    if (transition) waitForNextTrack();
    else move(1);
  });
  media.addEventListener('pause', () => {
    if (playRequested && media.paused && !media.ended && !transition) pause();
  });
  media.addEventListener('error', () => {
    if (!media.error) return;
    pause();
    showFeedback('곡을 불러오지 못했어요. 다시 재생하거나 다음 곡으로 이동해 주세요.');
  });

  function toggleShuffle() {
    preferences.cafeShuffle = !preferences.cafeShuffle;
    applyShuffle();
    persist();
    onSettings({ shuffleEnabled: preferences.cafeShuffle });
  }

  function applyShuffle() {
    for (const { shuffle: button } of views) button.setAttribute('aria-pressed', String(preferences.cafeShuffle));
    const current = transition?.index ?? trackIndex;
    order = preferences.cafeShuffle ? [current, ...shuffle(trackIndices.filter(index => index !== current))] : [];
    cursor = 0;
  }

  function toggleSpatial() {
    preferences.cafeSpatial = !preferences.cafeSpatial;
    for (const { spatial } of views) spatial.setAttribute('aria-pressed', String(preferences.cafeSpatial));
    output.setSpatial();
    persist();
    onSettings({ spatialAudioEnabled: preferences.cafeSpatial });
  }

  function syncVolume() {
    const percentage = preferences.cafeVolume + '%';
    for (const { volume, level } of views) {
      volume.value = preferences.cafeVolume;
      volume.style.setProperty('--sound-level', percentage);
      level.value = percentage;
    }
  }

  for (const view of views) {
    view.previous.addEventListener('click', () => move(-1));
    view.play.addEventListener('click', () => playRequested ? pause() : start());
    view.next.addEventListener('click', () => move(1));
    view.shuffle.setAttribute('aria-pressed', String(preferences.cafeShuffle));
    view.shuffle.addEventListener('click', toggleShuffle);
    view.spatial.setAttribute('aria-pressed', String(preferences.cafeSpatial));
    view.spatial.addEventListener('click', toggleSpatial);
    view.volume.addEventListener('input', () => {
      preferences.cafeVolume = Number(view.volume.value);
      syncVolume();
      output.setVolume();
      persist();
      onSettings({ volume: preferences.cafeVolume });
    });
  }
  syncVolume();
  setTrack(trackIndex);
  return {
    pause, refreshOutput: output.setSpatial,
    setSettings(settings) {
      const shuffleChanged = preferences.cafeShuffle !== settings.shuffleEnabled;
      preferences.cafeShuffle = settings.shuffleEnabled;
      preferences.cafeSpatial = settings.spatialAudioEnabled;
      preferences.cafeVolume = settings.volume;
      if (shuffleChanged) applyShuffle();
      for (const view of views) view.spatial.setAttribute('aria-pressed', String(preferences.cafeSpatial));
      syncVolume();
      output.setSpatial();
      output.setVolume();
      persist();
    }
  };
}

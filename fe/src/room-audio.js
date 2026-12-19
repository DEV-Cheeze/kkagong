import { onLanguageChange, setAttribute, setText, t } from './localization.js';
import { ambience } from './sound-catalog.js';
import { attachCafeMusic } from './cafe-music.js';
import { connectMusicOutput, createRoomImpulse } from './local-music.js';
import { attachYouTubePlayer } from './youtube-player.js';
import { api } from './api.js';
import { guestSettings } from './guest-api.js';

const storageKey = 'kkagong-room-audio-v1';
const normalize = (value, fallback) => Number.isFinite(value) ? Math.max(0, Math.min(100, value)) : fallback;
const nearbySeats = [[-.8, -2.6], [-.4, -3], [0, -2.4], [.4, -2.9], [.8, -2.55]];
const soundCodes = { rain: 'RAIN', fire: 'FIREPLACE', cafe: 'CAFE', pencil: 'WRITING', typing: 'KEYBOARD' };

function readPreferences() {
  let stored;
  try { stored = JSON.parse(localStorage.getItem(storageKey)); } catch {}
  const position = stored?.youtubePosition;
  const savedAmbience = stored?.ambience;
  const rain = savedAmbience?.rain ?? savedAmbience?.['rain-light'] ?? savedAmbience?.['rain-heavy'] ?? savedAmbience?.storm;
  return {
    youtubeLink: typeof stored?.youtubeLink === 'string' ? stored.youtubeLink : '',
    youtubePosition: Number.isFinite(position?.x) && Number.isFinite(position?.y) ? position : null,
    volume: normalize(stored?.volume, 35),
    cafeVolume: normalize(stored?.cafeVolume, 35),
    cafeShuffle: stored?.cafeShuffle === true,
    cafeSpatial: (stored?.cafeSpatial ?? stored?.spatial) === true,
    spatial: stored?.spatial === true,
    ambience: Object.fromEntries(ambience.map(({ id, volume }) => [id, normalize(id === 'rain' ? rain : savedAmbience?.[id], volume)]))
  };
}

function makeAmbienceMixer() {
  const AudioContext = window.AudioContext ?? window.webkitAudioContext;
  let context;
  let master;
  let output;
  let impulse;
  let analyser;
  let visualizing = false;
  let muted = false;

  async function unlock() {
    if (!AudioContext) return;
    if (!context) {
      context = new AudioContext();
      master = context.createDynamicsCompressor();
      master.threshold.value = -10;
      master.knee.value = 11;
      master.ratio.value = 6;
      master.attack.value = .006;
      master.release.value = .24;
      output = context.createGain();
      output.gain.value = muted ? 0 : 1;
      master.connect(output).connect(context.destination);
    }
    if (context.state !== 'running') await context.resume();
  }

  function player({ trim, cutoff, clips }) {
    const media = new Audio();
    media.loop = !clips;
    media.preload = 'none';
    let level;
    let panner;
    let lastSeat = -1;
    if (context) {
      level = context.createGain();
      level.gain.value = 0;
      const filter = context.createBiquadFilter();
      filter.type = 'lowpass';
      filter.frequency.value = cutoff;
      filter.Q.value = .5;
      let output = context.createMediaElementSource(media).connect(level).connect(filter);
      if (clips && context.createPanner) {
        panner = context.createPanner();
        panner.panningModel = 'HRTF';
        panner.distanceModel = 'inverse';
        panner.refDistance = 1.9;
        panner.rolloffFactor = .45;
        panner.positionY.value = -.35;
        panner.positionZ.value = -2.65;
        output = output.connect(panner);
      }
      output.connect(master);
    }
    return {
      media,
      moveNearby() {
        if (!panner) return;
        const seatCount = lastSeat < 0 ? nearbySeats.length : nearbySeats.length - 1;
        const choice = Math.floor(Math.random() * seatCount);
        lastSeat = lastSeat >= 0 && choice >= lastSeat ? choice + 1 : choice;
        const [x, z] = nearbySeats[lastSeat];
        panner.positionX.setTargetAtTime(x, context.currentTime, .12);
        panner.positionZ.setTargetAtTime(z, context.currentTime, .12);
      },
      setLevel(value) {
        if (level) level.gain.setTargetAtTime(value / 100 * trim * .76, context.currentTime, .025);
        else media.volume = value / 100;
      }
    };
  }

  return {
    unlock, player,
    setMuted(value) { muted = value; if (output) output.gain.value = muted ? 0 : 1; },
    isVisualizing: () => visualizing,
    setVisualizing(active) {
      visualizing = active;
      if (!active && analyser) {
        output.disconnect(analyser);
        analyser = undefined;
      }
    },
    getAnalyser() {
      if (!visualizing || context?.state !== 'running') return null;
      if (!analyser) {
        analyser = context.createAnalyser();
        analyser.fftSize = 2048;
        analyser.minDecibels = -86;
        analyser.maxDecibels = -24;
        analyser.smoothingTimeConstant = .46;
        output.connect(analyser);
      }
      return analyser;
    },
    connectMusic(media) {
      if (context?.state !== 'running') return null;
      return connectMusicOutput(context, master, media, impulse ??= createRoomImpulse(context), output);
    }
  };
}

export function attachRoomAudio({ onOpen, getDistance, onPlaybackChange }) {
  const get = id => document.getElementById(id);
  const toggle = get('room-audio-toggle');
  const panel = get('sound-panel');
  const stopEnvironment = get('sound-stop-env');
  const stopFocusEffects = get('focus-stop-effects');
  const effects = get('sound-effects');
  const effectVolumes = get('sound-effect-volumes');
  const focusEffects = get('focus-effects');
  const effectFeedback = [get('sound-feedback'), get('focus-effects-feedback')];
  const preferences = readPreferences();
  const mixer = makeAmbienceMixer();
  const channels = ambience.map(sound => ({
    ...sound,
    active: false,
    revision: 0,
    views: [],
    volume: preferences.ambience[sound.id],
    nextClip: sound.clips ? Math.floor(Math.random() * sound.clips.length) : 0
  }));
  const playingMusic = new Set();
  const writes = new Map();
  const edited = new Set();
  const restoredEffects = new Set();
  let connected = false;

  function queueSettings(path, patch) {
    if (!connected) return;
    edited.add(path);
    const save = writes.get(path) ?? { patch: {}, pending: Promise.resolve() };
    writes.set(path, save);
    Object.assign(save.patch, patch);
    clearTimeout(save.timer);
    save.timer = setTimeout(() => {
      const values = save.patch;
      save.patch = {};
      save.pending = save.pending.then(() => guestSettings(path, values)).catch(error => {
        showEffectFeedback(error.message || '소리 설정을 저장하지 못했어요.');
      });
    }, 250);
  }

  function channelSettings(channel, patch) {
    restoredEffects.delete(channel);
    queueSettings('sound-settings/' + soundCodes[channel.id], patch);
  }

  function persist() {
    try { localStorage.setItem(storageKey, JSON.stringify(preferences)); } catch {}
  }

  function close(restoreFocus = false) {
    if (panel.hidden) return;
    panel.hidden = true;
    toggle.setAttribute('aria-expanded', 'false');
    if (restoreFocus) toggle.focus({ preventScroll: true });
  }

  function showActiveAudio() {
    const active = playingMusic.size > 0 || channels.some(channel => channel.active);
    if (active === toggle.hasAttribute('data-playing')) return;
    toggle.toggleAttribute('data-playing', active);
    const label = active ? '음악·환경음 설정, 재생 중' : '음악·환경음 설정';
    setAttribute(toggle, 'aria-label', label);
    setAttribute(toggle, 'data-tooltip', label);
  }

  function markMusicPlaying(source, playing) {
    if (playing) playingMusic.add(source);
    else playingMusic.delete(source);
    showActiveAudio();
    onPlaybackChange?.();
  }

  function updatePlayback(channel) {
    for (const { button, controls, compact } of channel.views) {
      button.setAttribute('aria-pressed', String(channel.active));
      if (!channel.active && controls.contains(document.activeElement)) button.focus({ preventScroll: true });
      if (compact) controls.inert = !channel.active;
      else controls.hidden = !channel.active;
    }
    stopFocusEffects.hidden = stopEnvironment.hidden = !channels.some(item => item.active);
    showActiveAudio();
    onPlaybackChange?.();
  }

  function showEffectFeedback(message) {
    for (const feedback of effectFeedback) {
      feedback.textContent = message;
      feedback.hidden = !message;
    }
  }

  async function playEffect(channel) {
    const { media } = channel.player;
    let clip = channel.id;
    if (channel.clips) {
      clip = channel.clips[channel.nextClip];
      channel.nextClip = (channel.nextClip + 1) % channel.clips.length;
      channel.player.moveNearby();
    }
    const url = new URL('./assets/audio/' + clip + '.mp3', import.meta.url).href;
    if (media.src !== url || media.error) media.src = url;
    else if (channel.clips) media.currentTime = 0;
    await media.play();
  }

  function effectFailed(channel, revision) {
    if (!channel.active || revision !== channel.revision) return;
    setPlaying(channel, false);
    showEffectFeedback(t('{sound} 음원을 재생하지 못했어요. 다시 눌러 주세요.', { sound: t(channel.label) }));
  }

  function createEffectPlayer(channel) {
    const player = mixer.player(channel);
    const { media } = player;
    media.addEventListener('pause', () => {
      if (channel.active && media.paused && !media.ended && !media.error) setPlaying(channel, false);
    });
    media.addEventListener('error', () => {
      if (media.error) effectFailed(channel, channel.revision);
    });
    media.addEventListener('ended', async () => {
      if (!channel.active || !media.ended) return;
      if (!channel.clips) {
        setPlaying(channel, false);
        return;
      }
      const revision = channel.revision;
      try {
        await playEffect(channel);
      } catch {
        effectFailed(channel, revision);
      }
    });
    return player;
  }

  async function setPlaying(channel, active) {
    const revision = ++channel.revision;
    channel.active = active;
    if (!active) {
      channel.player?.media.pause();
      updatePlayback(channel);
      return;
    }
    showEffectFeedback('');
    try {
      const ready = mixer.unlock();
      channel.player ??= createEffectPlayer(channel);
      channel.player.setLevel(channel.volume);
      updatePlayback(channel);
      await Promise.all([ready, playEffect(channel)]);
    } catch {
      effectFailed(channel, revision);
    }
  }

  function changeEffect(channel, active) {
    channelSettings(channel, { enabled: active });
    setPlaying(channel, active);
  }

  function setChannelVolume(channel, value) {
    channel.volume = value;
    for (const view of channel.views) {
      view.input.value = value;
      view.output.value = value + '%';
      if (view.compact) view.input.style.setProperty('--sound-level', view.output.value);
    }
    channel.player?.setLevel(value);
    preferences.ambience[channel.id] = value;
    persist();
  }

  function makeEffectView(channel, compact) {
    const button = document.createElement('button');
    button.type = 'button';
    button.className = compact ? 'focus-sound-row' : 'cassette-key';
    setText(button, channel.label);
    button.setAttribute('aria-pressed', 'false');
    button.addEventListener('click', () => changeEffect(channel, !channel.active));
    const volumeLabel = document.createElement('label');
    volumeLabel.className = compact ? 'focus-sound-volume' : 'sound-volume';
    const label = document.createElement('span');
    setText(label, compact ? '볼륨' : channel.label);
    const output = document.createElement('output');
    const input = document.createElement('input');
    input.type = 'range';
    input.min = '0';
    input.max = '100';
    input.id = (compact ? 'focus-sound-volume-' : 'sound-volume-') + channel.id;
    setAttribute(input, 'aria-label', '{sound} 볼륨', { sound: t(channel.label) });
    output.setAttribute('for', input.id);
    input.value = channel.volume;
    output.value = channel.volume + '%';
    if (compact) input.style.setProperty('--sound-level', output.value);
    input.addEventListener('input', () => {
      setChannelVolume(channel, Number(input.value));
      channelSettings(channel, { volume: channel.volume });
    });
    volumeLabel.append(label, ...(compact ? [input, output] : [output, input]));
    let controls = volumeLabel;
    if (compact) {
      const content = document.createElement('div');
      content.append(volumeLabel);
      controls = document.createElement('div');
      controls.className = 'focus-effect-volume';
      controls.id = 'focus-effect-volume-' + channel.id;
      controls.inert = true;
      controls.append(content);
      button.setAttribute('aria-controls', controls.id);
    } else {
      controls.hidden = true;
    }
    onLanguageChange(() => setAttribute(input, 'aria-label', '{sound} 볼륨', { sound: t(channel.label) }));
    const view = { button, controls, input, output, compact };
    channel.views.push(view);
    return view;
  }

  const youtube = attachYouTubePlayer({
    preferences, persist, getDistance,
    onPlaybackChange: playing => markMusicPlaying('youtube', playing),
    onOpen() {
      cafeMusic.pause();
      close();
    },
    onClose() { toggle.focus({ preventScroll: true }); }
  });
  const cafeMusic = attachCafeMusic({
    preferences, persist, mixer, getDistance,
    onPlaybackChange: playing => markMusicPlaying('cafe', playing),
    onPlay: youtube.close,
    onSettings: patch => queueSettings('music-settings', patch)
  });
  const spatial = get('sound-spatial');
  spatial.setAttribute('aria-pressed', String(preferences.spatial));
  spatial.addEventListener('click', () => {
    preferences.spatial = !preferences.spatial;
    spatial.setAttribute('aria-pressed', String(preferences.spatial));
    youtube.setSpatial();
    persist();
  });
  for (const channel of channels) {
    const room = makeEffectView(channel, false);
    effects.append(room.button);
    effectVolumes.append(room.controls);
    const focus = makeEffectView(channel, true);
    const row = document.createElement('li');
    row.append(focus.button, focus.controls);
    focusEffects.append(row);
  }
  for (const [index, button] of [stopEnvironment, stopFocusEffects].entries()) {
    button.addEventListener('click', () => {
      const firstActive = channels.find(channel => channel.active);
      for (const channel of channels) if (channel.active || restoredEffects.has(channel)) changeEffect(channel, false);
      firstActive?.views[index].button.focus({ preventScroll: true });
    });
  }
  get('sound-close').addEventListener('click', () => close(true));
  toggle.addEventListener('click', () => {
    if (!panel.hidden) {
      close();
      return;
    }
    onOpen();
    panel.hidden = false;
    toggle.setAttribute('aria-expanded', 'true');
  });

  document.addEventListener('click', event => {
    if (!event.isTrusted) return;
    for (const channel of restoredEffects) {
      if (channel.views.some(view => view.button.contains(event.target))) continue;
      restoredEffects.delete(channel);
      setPlaying(channel, true);
    }
  });

  return {
    isOpen: () => !panel.hidden,
    close,
    connect(settings) {
      connected = true;
      mixer.setMuted(settings.masterMuted);
      api('/guests/me/music-settings').then(data => {
        if (!edited.has('music-settings')) cafeMusic.setSettings(data);
      }).catch(error => showEffectFeedback(error.message));
      api('/guests/me/sound-settings').then(data => {
        const byCode = new Map(data.map(item => [item.soundCodes, item]));
        for (const channel of channels) {
          const code = soundCodes[channel.id];
          const saved = byCode.get(code);
          if (!saved || edited.has('sound-settings/' + code)) continue;
          setChannelVolume(channel, saved.volume);
          if (saved.enabled) restoredEffects.add(channel);
        }
      }).catch(error => showEffectFeedback(error.message));
    },
    hasLocalPlayback: () => playingMusic.has('cafe') || channels.some(channel => channel.active),
    getAnalyser: mixer.getAnalyser,
    setVisualizing(active) {
      if (active === mixer.isVisualizing()) return;
      mixer.setVisualizing(active);
      if (active) cafeMusic.refreshOutput();
    }
  };
}

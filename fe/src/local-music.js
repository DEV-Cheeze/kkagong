import { setAttribute } from './localization.js';
function distanceGain(distance) {
  return 1 / (1 + Math.max(0, distance - 2.5) * .09);
}

export function createRoomImpulse(context) {
  const rate = context.sampleRate;
  const length = Math.round(rate * .76);
  const buffer = context.createBuffer(2, length, rate);
  const bounces = [
    [[.012, .32], [.023, .26], [.038, .21], [.052, .15], [.067, .09]],
    [[.016, .32], [.027, .25], [.034, .21], [.059, .15], [.073, .09]]
  ];
  const diffuseStart = Math.round(rate * .034);
  const diffuseScale = .032 * Math.sqrt(48000 / rate);
  let seed = 0x50d3ac1d;
  for (const [channel, arrivals] of bounces.entries()) {
    const samples = buffer.getChannelData(channel);
    for (const [delay, gain] of arrivals) {
      const start = Math.round(rate * delay);
      samples[start] = gain * .60;
      samples[start + 1] = gain * .29;
      samples[start + 2] = gain * .11;
    }
    let diffuse = 0;
    for (let i = diffuseStart; i < length; i++) {
      const time = (i - diffuseStart) / rate;
      seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
      diffuse = diffuse * .68 + (seed / 2147483648 - 1) * .32;
      samples[i] += diffuse * diffuseScale * Math.min(1, time / .027) * Math.exp(-9.8 * time);
    }
    const energy = Math.sqrt(samples.reduce((sum, value) => sum + value * value, 0));
    for (let i = 0; i < length; i++) samples[i] /= energy;
  }
  return buffer;
}

export function connectMusicOutput(context, master, media, impulse, output) {
  const level = context.createGain();
  const dry = context.createGain();
  const room = context.createGain();
  const reflections = context.createGain();
  const bass = context.createBiquadFilter();
  const treble = context.createBiquadFilter();
  const echo = context.createConvolver();
  bass.type = 'highpass';
  bass.frequency.value = 130;
  treble.type = 'lowpass';
  echo.normalize = false;
  echo.buffer = impulse;
  reflections.gain.value = .45;
  room.gain.value = 0;
  level.gain.value = media.volume;
  level.connect(dry).connect(output);
  level.connect(bass).connect(treble);
  treble.connect(room).connect(master);
  treble.connect(echo).connect(reflections).connect(room);
  context.createMediaElementSource(media).connect(level);
  media.volume = 1;

  return {
    setLevel(volume, distance) {
      const spatial = distance !== null;
      const now = context.currentTime;
      level.gain.setTargetAtTime(volume, now, .025);
      dry.gain.setTargetAtTime(spatial ? 0 : 1, now, .045);
      room.gain.setTargetAtTime(spatial ? distanceGain(distance) * .83 : 0, now, .070);
      if (spatial) treble.frequency.setTargetAtTime(Math.max(2600, 6600 - distance * 310), now, .09);
    }
  };
}

export function attachMusicOutput({ media, mixer, getDistance, getVolume, isSpatial }) {
  let mix;
  let connecting;
  let distanceTimer = 0;
  let fadeGain = 1;

  function setVolume() {
    const spatial = isSpatial();
    const distance = spatial ? getDistance() : null;
    const position = spatial && !Number.isFinite(distance) ? 0 : distance;
    const gain = getVolume() / 100 * fadeGain;
    if (mix) mix.setLevel(gain, position);
    else media.volume = gain * distanceGain(position ?? 0);
  }

  function setFade(gain) {
    if (gain === fadeGain) return;
    fadeGain = gain;
    setVolume();
  }

  function isPlaying() {
    return !media.paused && !media.ended && !media.error;
  }

  function followSeat() {
    const follow = isPlaying() && isSpatial() && !document.hidden;
    if (follow && !distanceTimer) distanceTimer = window.setInterval(setVolume, 160);
    if (!follow && distanceTimer) {
      window.clearInterval(distanceTimer);
      distanceTimer = 0;
    }
  }

  function setSpatial() {
    setVolume();
    followSeat();
    if (!isPlaying() || (!isSpatial() && !mixer.isVisualizing() && !mix) || connecting) return;
    connecting = mixer.unlock().then(() => {
      if (isPlaying() && (isSpatial() || mixer.isVisualizing())) mix ??= mixer.connectMusic(media);
      setVolume();
    }).catch(() => {
      // The media element can still play if the browser can't resume Web Audio.
    }).finally(() => { connecting = null; });
  }

  for (const event of ['play', 'pause', 'ended', 'error', 'emptied']) media.addEventListener(event, followSeat);
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) followSeat();
    else setSpatial();
  });

  return { setVolume, setSpatial, setFade };
}

export function showMusicPlayKey(button, playing) {
  button.setAttribute('aria-pressed', String(playing));
  setAttribute(button, 'data-tooltip', playing ? '일시정지' : '재생');
  button.querySelector('use').setAttribute('href', playing ? '#pause-glyph' : '#play-glyph');
}

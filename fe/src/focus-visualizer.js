const preferenceKey = 'kkagong-focus-visualizer-v1';
const bandEdges = [42, 185, 1250, 6500];
const sampleInterval = 25;
const waveSegments = 64;
const wavePoints = Array.from({ length: waveSegments + 1 }, (_, index) => {
  const offset = index / waveSegments;
  const bass = offset * 7.6;
  const mid = offset * 15.8;
  const treble = offset * 25;
  return {
    offset,
    bassSin: Math.sin(bass), bassCos: Math.cos(bass),
    midSin: Math.sin(mid), midCos: Math.cos(mid),
    trebleSin: Math.sin(treble), trebleCos: Math.cos(treble)
  };
});
const palettes = {
  focus: { upper: [217, 170, 123], lower: [150, 100, 66], line: [239, 199, 153] },
  rest: { upper: [179, 189, 142], lower: [117, 134, 96], line: [211, 222, 165] }
};

function blendColor(key, mix, opacity) {
  const start = palettes.focus[key];
  const end = palettes.rest[key];
  const channels = start.map((value, index) => Math.round(value + (end[index] - value) * mix));
  return `rgba(${channels.join(',')},${opacity})`;
}

function follow(current, target, elapsed, rise, fall) {
  return current + (target - current) * (1 - Math.exp(-elapsed / (target > current ? rise : fall)));
}

export function attachFocusVisualizer({ screen, roomAudio }) {
  const canvas = document.getElementById('focus-visualizer');
  const toggle = document.getElementById('focus-visualizer-toggle');
  const context = canvas.getContext('2d');
  if (!context || !(window.AudioContext || window.webkitAudioContext)) {
    toggle.disabled = true;
    return () => {};
  }

  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
  const peaks = new Float32Array(bandEdges.length - 1);
  const levels = new Float32Array(peaks.length);
  let enabled = false;
  let sampling = false;
  let frame = 0;
  let lastFrame = 0;
  let nextSample = 0;
  let lastAnalyser;
  let samples;
  let waveform;
  let bandBins;
  let bassAverage;
  let loudnessAverage;
  let beatTarget = 0;
  let beat = 0;
  let wavePhase = 0;
  let phaseTarget = readPhaseTarget();
  let paletteMix = phaseTarget;
  let paletteMoving = false;
  let fill;
  let stroke;
  let scale = 1;
  let paintedTop = canvas.height;
  let paintedStill = false;
  try { enabled = localStorage.getItem(preferenceKey) === 'true'; } catch {}

  function readPhaseTarget() {
    return Number(screen.dataset.timerPhase === 'short' || screen.dataset.timerPhase === 'long');
  }

  function sampleAudio() {
    peaks.fill(0);
    beatTarget = 0;
    const analyser = roomAudio.getAnalyser();
    if (!analyser) return;
    if (analyser !== lastAnalyser) {
      const binsPerHz = analyser.fftSize / analyser.context.sampleRate;
      samples = new Uint8Array(analyser.frequencyBinCount);
      waveform = new Float32Array(analyser.fftSize);
      bandBins = bandEdges.map(hz => Math.min(samples.length, Math.max(1, Math.round(hz * binsPerHz))));
      bassAverage = loudnessAverage = undefined;
      lastAnalyser = analyser;
    }
    analyser.getByteFrequencyData(samples);
    for (let band = 0; band < peaks.length; band++) {
      let peak = 0;
      for (let bin = bandBins[band]; bin < bandBins[band + 1]; bin++) peak = Math.max(peak, samples[bin]);
      peaks[band] = peak / 255;
    }

    analyser.getFloatTimeDomainData(waveform);
    let power = 0;
    for (let index = 0; index < waveform.length; index += 2) power += waveform[index] ** 2;
    const loudness = Math.sqrt(power * 2 / waveform.length);
    bassAverage ??= peaks[0];
    loudnessAverage ??= loudness;

    // Short accents lift the wave before the slower averages catch up.
    const bassRise = (peaks[0] - bassAverage) * 3.8;
    const loudnessRise = (loudness - loudnessAverage) / (.024 + loudnessAverage * .8);
    beatTarget = Math.max(0, Math.min(1, Math.max(bassRise, loudnessRise) - .08));
    bassAverage += (peaks[0] - bassAverage) * .085;
    loudnessAverage += (loudness - loudnessAverage) * .085;
  }

  function updatePalette() {
    let mix = paletteMix;
    if (paletteMoving) {
      const value = Number.parseFloat(getComputedStyle(screen).getPropertyValue('--focus-phase-mix'));
      mix = Number.isFinite(value) ? value : phaseTarget;
      paletteMoving = Math.abs(mix - phaseTarget) > .0001;
    }
    if (fill && mix === paletteMix) return false;
    paletteMix = mix;
    fill = context.createLinearGradient(0, canvas.height * .26, 0, canvas.height);
    fill.addColorStop(0, blendColor('upper', mix, .25));
    fill.addColorStop(1, blendColor('lower', mix, .08));
    stroke = blendColor('line', mix, .52);
    return true;
  }

  function draw() {
    const paletteChanged = updatePalette();
    const { width, height } = canvas;
    const [low, mid, high] = levels;
    const still = low === 0 && mid === 0 && high === 0 && beat === 0;
    if (still && paintedStill && !paletteChanged) return;
    if (paintedTop < height) context.clearRect(0, paintedTop, width, height - paintedTop);
    paintedStill = still;

    const energy = low * .56 + mid * .31 + high * .13;
    const calm = reducedMotion.matches;
    const pulse = calm ? beat * .4 : beat;
    const baseline = .91 - energy * .4 - pulse * .086;
    const phase = calm ? 0 : wavePhase;
    const amplitude = 1 + pulse * .3;
    const bass = low * .19;
    const mids = mid * .085;
    const treble = high * .026;
    const bassSin = Math.sin(phase);
    const bassCos = Math.cos(phase);
    const midSin = Math.sin(phase * .62);
    const midCos = Math.cos(phase * .62);
    const trebleSin = Math.sin(phase * .84);
    const trebleCos = Math.cos(phase * .84);
    let waveTop = height;

    // Only the phase changes between frames. Reuse the fixed sine and cosine samples.
    context.beginPath();
    for (const point of wavePoints) {
      const swell = bass * (point.bassSin * bassCos - point.bassCos * bassSin)
        + mids * (point.midSin * midCos + point.midCos * midSin)
        + treble * (point.trebleSin * trebleCos - point.trebleCos * trebleSin);
      const y = (baseline + swell * amplitude) * height;
      waveTop = Math.min(waveTop, y);
      if (point.offset === 0) context.moveTo(0, y);
      else context.lineTo(point.offset * width, y);
    }
    context.globalAlpha = .14 + .86 * Math.min(1, energy * 2.5);
    context.lineWidth = 1.25 * scale;
    // Include the stroke joins and antialiased pixels in the next clear.
    paintedTop = Math.max(0, Math.floor(waveTop - context.lineWidth * context.miterLimit / 2 - 2));
    context.strokeStyle = stroke;
    context.stroke();
    context.lineTo(width, height);
    context.lineTo(0, height);
    context.closePath();
    context.fillStyle = fill;
    context.fill();
  }

  function resize() {
    const { clientWidth, clientHeight } = canvas;
    if (!clientWidth || !clientHeight) return;
    const nextScale = Math.min(window.devicePixelRatio || 1, 1.5, 1440 / clientWidth);
    if (scale !== nextScale) paintedStill = false;
    scale = nextScale;
    const width = Math.max(1, Math.round(clientWidth * scale));
    const height = Math.max(1, Math.round(clientHeight * scale));
    if (width === canvas.width && height === canvas.height && fill) return;
    canvas.width = width;
    canvas.height = height;
    fill = undefined;
    paintedTop = height;
    paintedStill = false;
    if (canvas.hasAttribute('data-visible')) draw();
  }

  function animate(now) {
    if (sampling && now >= nextSample) {
      sampleAudio();
      nextSample = now + sampleInterval;
    }
    const elapsed = lastFrame ? Math.min(50, now - lastFrame) : 16.7;
    lastFrame = now;
    for (let band = 0; band < levels.length; band++) {
      levels[band] = follow(levels[band], peaks[band], elapsed, 43, 185);
    }
    beat = follow(beat, beatTarget, elapsed, 29, 168);
    wavePhase += elapsed * (.001 + beat * .0032);

    const moving = sampling || beat > .004 || levels.some(level => level > .004);
    if (!moving) {
      levels.fill(0);
      beat = 0;
      lastFrame = 0;
    }
    draw();
    frame = moving || paletteMoving ? requestAnimationFrame(animate) : 0;
  }

  function refresh() {
    const visible = enabled && screen.open && !screen.hasAttribute('data-closing') && !document.hidden;
    sampling = visible && roomAudio.hasLocalPlayback();
    canvas.toggleAttribute('data-visible', visible);
    roomAudio.setVisualizing(sampling);
    if (!sampling) {
      peaks.fill(0);
      beatTarget = 0;
      nextSample = 0;
      lastAnalyser = undefined;
    }
    if (!visible) {
      cancelAnimationFrame(frame);
      frame = lastFrame = 0;
      levels.fill(0);
      beat = 0;
      return;
    }
    if (!frame) {
      resize();
      draw();
      if (sampling || paletteMoving) frame = requestAnimationFrame(animate);
    }
  }

  toggle.setAttribute('aria-pressed', String(enabled));
  toggle.addEventListener('click', () => {
    enabled = !enabled;
    toggle.setAttribute('aria-pressed', String(enabled));
    try { localStorage.setItem(preferenceKey, String(enabled)); } catch {}
    refresh();
  });
  document.addEventListener('visibilitychange', refresh);
  new ResizeObserver(resize).observe(canvas);
  new MutationObserver(() => {
    const next = readPhaseTarget();
    if (next === phaseTarget) return;
    phaseTarget = next;
    paletteMoving = true;
    if (canvas.hasAttribute('data-visible') && !frame) frame = requestAnimationFrame(animate);
  }).observe(screen, { attributes: true, attributeFilter: ['data-timer-phase'] });
  return refresh;
}

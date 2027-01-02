import * as THREE from './vendor/three.module.min.js';
import { groupAt } from './scene-mesh.js';
import { tabletopProps } from './props/tabletop-props.js';

async function previewRenderer(canvas) {
  const options = { alpha: true, antialias: false };
  const context = canvas.getContext('webgl2', options);
  if (context) {
    const renderer = new THREE.WebGLRenderer({ canvas, context, ...options });
    renderer.setClearColor(0, 0);
    return renderer;
  }
  const { SoftwareRenderer } = await import('./software-renderer.js');
  const renderer = new SoftwareRenderer(canvas);
  renderer.shadowMap.enabled = false;
  return renderer;
}

export async function createThumbnailRenderer() {
  const buffer = document.createElement('canvas');
  const renderer = await previewRenderer(buffer);
  let renderWidth = 0;
  let renderHeight = 0;

  return canvas => {
    const target = canvas.getContext('2d');
    return {
      setSize(width, height) {
        canvas.width = width;
        canvas.height = height;
      },
      render(scene, camera) {
        const { width, height } = canvas;
        if (width !== renderWidth || height !== renderHeight) {
          renderer.setSize(width, height, false);
          renderWidth = width;
          renderHeight = height;
        }
        renderer.render(scene, camera);
        // Publish this card before the shared renderer draws the next one.
        target.globalCompositeOperation = 'copy';
        target.drawImage(buffer, 0, 0);
      }
    };
  };
}

const fullTurn = 2 * Math.PI;
const orbitDuration = 8500;
const idleDelay = 2200;
const initialYaw = .49;
const framing = {
  laptop: { aimHeight: .19, thumbnailRadius: .38 },
  tablet: { aimHeight: .15, thumbnailRadius: .32 },
  workbook: { aimHeight: .045, thumbnailRadius: .26 },
  notebook: { aimHeight: .045, thumbnailRadius: .26 },
  'legal-pad': { aimHeight: .059, thumbnailRadius: .23 },
  'hardcover-book': { aimHeight: .05, thumbnailRadius: .27 }
};

export async function createPropPreview(canvas, { thumbnailRenderer } = {}) {
  const thumbnail = Boolean(thumbnailRenderer);
  const renderer = thumbnail ? thumbnailRenderer(canvas) : await previewRenderer(canvas);
  const stage = new THREE.Scene();
  const camera = new THREE.OrthographicCamera(-1, 1, 1, -1, .1, 10);
  const propRoot = groupAt(stage);
  const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
  const models = new Map();
  let selected;
  let visible = false;
  let scheduled = 0;
  let frameTimer = 0;
  let yaw = initialYaw;
  let elevation = .60;
  let zoom = 1;
  let frame = framing.laptop;
  let opened = true;
  let playback = 0;
  let mode = thumbnail ? 'still' : 'focus';
  let autoRotate = false;
  let held = false;
  let resumeAt = 0;
  let lastOrbitFrame;
  let renderWidth = 0;
  let renderHeight = 0;

  const key = new THREE.DirectionalLight('#fff2df', 2.05);
  key.position.set(-2, 4, 3);
  const rim = new THREE.DirectionalLight('#d4e4ff', .92);
  rim.position.set(2, 1, -3);
  stage.add(new THREE.AmbientLight('#fff1dd', 1.02), key, rim);

  function invalidate() {
    if (visible && !scheduled) scheduled = requestAnimationFrame(render);
  }
  function render(now) {
    scheduled = 0;
    clearTimeout(frameTimer);
    if (!visible) return;
    const canAnimate = !reducedMotion.matches && mode !== 'still';
    const orbit = Boolean(selected && canAnimate && autoRotate && !held);
    const rotating = orbit && now >= resumeAt;
    if (rotating && lastOrbitFrame !== undefined) {
      yaw = (yaw + fullTurn * Math.min(now - lastOrbitFrame, 50) / orbitDuration) % fullTurn;
    }
    lastOrbitFrame = rotating ? now : undefined;
    const moving = selected?.animate?.(now, canAnimate);
    const lift = selected?.previewLift ?? 0;
    const fittedZoom = zoom / (1 + lift * 1.35);
    if (camera.zoom !== fittedZoom) {
      camera.zoom = fittedZoom;
      camera.updateProjectionMatrix();
    }
    const radius = 2.8 * Math.cos(elevation);
    const targetY = frame.aimHeight + lift;
    camera.position.set(radius * Math.sin(yaw), targetY + 2.8 * Math.sin(elevation), radius * Math.cos(yaw));
    camera.lookAt(0, targetY, 0);
    camera.updateMatrixWorld();
    renderer.render(stage, camera);
    if (moving || rotating) invalidate();
    else {
      const nextMotion = selected?.animated ? now + 56 : selected?.nextAnimationAt ?? Infinity;
      const nextFrame = Math.min(canAnimate ? nextMotion : Infinity, orbit ? resumeAt : Infinity);
      if (Number.isFinite(nextFrame)) frameTimer = window.setTimeout(invalidate, Math.max(12, nextFrame - performance.now()));
    }
  }
  function resize() {
    if (!visible) return;
    const width = Math.max(1, Math.round(canvas.clientWidth / 2));
    const height = Math.max(1, Math.round(canvas.clientHeight / 2));
    const aspect = width / height;
    const halfHeight = thumbnail ? Math.max(frame.thumbnailRadius, .36 / aspect) : Math.max(.34, .40 / aspect);
    camera.left = -halfHeight * aspect;
    camera.right = halfHeight * aspect;
    camera.top = halfHeight;
    camera.bottom = -halfHeight;
    camera.updateProjectionMatrix();
    if (width !== renderWidth || height !== renderHeight) {
      renderer.setSize(width, height, false);
      renderWidth = width;
      renderHeight = height;
    }
    invalidate();
  }

  function setOpen(open, animate = !reducedMotion.matches) {
    opened = open;
    selected?.setOpen(open, performance.now(), animate);
    invalidate();
  }

  function play() {
    setOpen(!opened);
    playback = window.setTimeout(play, opened ? focusDuration() : 1750);
  }

  const focusDuration = () => selected?.previewFocusDuration ?? 2400;

  function setMode(next) {
    const startWithRest = thumbnail && mode === 'still' && selected?.thumbnailOpen !== false;
    mode = next;
    clearTimeout(playback);
    if (mode === 'still') {
      yaw = initialYaw;
      setOpen(selected?.thumbnailOpen ?? true, false);
      return;
    }
    setOpen(mode !== 'rest' && !(mode === 'auto' && startWithRest));
    if (visible && mode === 'auto' && !reducedMotion.matches) {
      playback = window.setTimeout(play, opened ? focusDuration() : 1750);
    }
  }

  function deferOrbit() {
    lastOrbitFrame = undefined;
    resumeAt = performance.now() + idleDelay;
    invalidate();
  }

  reducedMotion.addEventListener('change', () => { if (visible) setMode(mode); });

  return {
    resize,
    redraw() { if (visible) renderer.render(stage, camera); },
    show() { visible = true; resize(); },
    hide() {
      visible = false;
      lastOrbitFrame = undefined;
      resumeAt = 0;
      clearTimeout(playback);
      clearTimeout(frameTimer);
      cancelAnimationFrame(scheduled);
      scheduled = 0;
    },
    selectProp(type, color) {
      const key = `${type}/${color}`;
      if (selected && selected === models.get(key)) return;
      if (selected) selected.model.visible = false;
      if (!models.has(key)) models.set(key, tabletopProps[type].create(propRoot, color, { preview: true }));
      selected = models.get(key);
      frame = framing[type];
      selected.model.visible = true;
      selected.setOpen(mode === 'still' ? selected.thumbnailOpen ?? true : opened, performance.now(), false);
      invalidate();
    },
    zoomBy(factor) {
      zoom = THREE.MathUtils.clamp(zoom * factor, .7, 1.85);
      deferOrbit();
    },
    turn(horizontal, vertical = 0) {
      yaw = (yaw + horizontal) % fullTurn;
      elevation = THREE.MathUtils.clamp(elevation + vertical, .14, 1.33);
      deferOrbit();
    },
    setAutoRotate(enabled) {
      autoRotate = enabled;
      lastOrbitFrame = undefined;
      invalidate();
    },
    holdRotation(holding) {
      held = holding;
      deferOrbit();
    },
    setMode
  };
}

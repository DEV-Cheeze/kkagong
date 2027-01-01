import * as THREE from '../vendor/three.module.min.js';
import { batch, groupAt, horizontalPlane, mapped, roundedBlock } from '../scene-mesh.js';

export const pageWidth = .208;
export const pageDepth = .306;
export const paperBookFootprint = { halfWidth: .255, front: .162, back: .162, height: .25 };
const pageTop = .027;
const coverThickness = .005;
const coverWidth = pageWidth + .007;
const coverDepth = pageDepth + .011;
const coverDuration = 640;
const turnDuration = 920;

function doubleSidedPage(parent, art) {
  const width = pageWidth - .006;
  const depth = pageDepth - .006;
  const geometry = new THREE.PlaneGeometry(width, depth, 12, 1);
  const front = new THREE.Mesh(geometry, mapped(art.right[0], '#ffffff', { flatShading: false }));
  const back = new THREE.Mesh(geometry, mapped(art.turnBack[0], '#ffffff', { flatShading: false, side: THREE.BackSide }));
  const sheet = groupAt(parent);
  sheet.name = 'book-turning-page';
  sheet.visible = false;
  sheet.add(front, back);
  sheet.traverse(mesh => { if (mesh.isMesh) mesh.raycast = () => {}; });

  function shape(amount) {
    const positions = geometry.getAttribute('position');
    const uv = geometry.getAttribute('uv');
    const bend = Math.sin(amount * Math.PI);
    for (let i = 0; i < positions.count; i++) {
      const across = uv.getX(i);
      const angle = Math.PI * amount + .48 * bend * across;
      positions.setXYZ(i, across * width * Math.cos(angle), .0015 + across * width * Math.sin(angle), (.5 - uv.getY(i)) * depth);
    }
    positions.needsUpdate = true;
    geometry.computeVertexNormals();
  }
  // The page always sweeps within this fixed bound.
  geometry.boundingSphere = new THREE.Sphere(new THREE.Vector3(), Math.hypot(width, depth / 2));
  return { model: sheet, front, back, shape, dispose() {
    geometry.dispose();
    front.material.dispose();
    back.material.dispose();
  } };
}

export function createPaperBook(parent, { name, coverColor, paperColor, art, binding, stationery, preview }) {
  const model = groupAt(parent);
  model.name = `table-${name}`;
  const spine = groupAt(model, -.018);
  const bottom = groupAt(spine);
  roundedBlock(bottom, coverColor, coverWidth / 2, coverThickness / 2, 0, coverWidth, coverThickness, coverDepth, .006);
  roundedBlock(bottom, paperColor, pageWidth / 2, .0155, 0, pageWidth, .021, pageDepth, .004);
  binding(bottom);
  batch(bottom);

  const cover = groupAt(spine);
  cover.name = 'book-front-cover';
  roundedBlock(cover, coverColor, coverWidth / 2, 0, 0, coverWidth, coverThickness, coverDepth, .006);
  roundedBlock(cover, paperColor, pageWidth / 2, -.010, 0, pageWidth, .014, pageDepth, .003);
  batch(cover);
  const coverArt = horizontalPlane(cover, mapped(art.cover), coverWidth / 2, .0026, 0, coverWidth - .005, coverDepth - .005);
  const left = horizontalPlane(cover, mapped(art.left[0]), pageWidth / 2, -.0171, 0, pageWidth - .006, pageDepth - .006);
  left.rotation.x = Math.PI / 2;
  left.rotateZ(Math.PI);
  left.name = 'book-left-page';
  const right = horizontalPlane(spine, mapped(art.right[0]), pageWidth / 2, pageTop, 0, pageWidth - .006, pageDepth - .006);
  right.name = 'book-right-page';
  const turning = doubleSidedPage(spine, art);
  turning.model.position.y = pageTop;
  const accessories = stationery(model);
  let progress = 0;
  let focused = false;
  let motion;
  let page = 0;
  let nextTurn = Infinity;
  let turningSince;
  const firstTurnDelay = preview ? 6200 : 29000;
  const turnInterval = preview ? 12500 : 41000;

  function apply(amount) {
    progress = amount;
    const opened = THREE.MathUtils.smoothstep(amount, .29, 1);
    cover.position.y = THREE.MathUtils.lerp(.030, .009, opened);
    cover.rotation.z = Math.PI * opened;
    accessories.update?.(THREE.MathUtils.smoothstep(amount, 0, .29));
    model.userData.tabletopPose = Math.round(amount * 8);
  }

  function stopTurn() {
    if (turningSince === undefined) return;
    turningSince = undefined;
    turning.model.visible = false;
    left.material.map = art.left[page];
  }

  apply(0);
  return {
    model,
    surfaceOffset: 0,
    thumbnailOpen: false,
    previewFocusDuration: 9000,
    get nextAnimationAt() { return nextTurn; },
    setOpen(open, now, allowMotion = true) {
      if (open !== focused) {
        focused = open;
        stopTurn();
        nextTurn = open ? now + firstTurnDelay : Infinity;
      }
      if (!allowMotion) {
        motion = undefined;
        apply(Number(open));
      } else if (progress !== Number(open)) {
        motion = { from: progress, start: now };
      }
    },
    animate(now, allowMotion = true) {
      if (motion) {
        const fraction = allowMotion ? Math.min(1, (now - motion.start) / coverDuration) : 1;
        apply(THREE.MathUtils.lerp(motion.from, Number(focused), THREE.MathUtils.smootherstep(fraction, 0, 1)));
        if (fraction === 1) motion = undefined;
        return true;
      }
      if (!allowMotion) {
        stopTurn();
        if (focused) nextTurn = now + firstTurnDelay;
        return false;
      }
      if (!focused) return false;
      if (now >= nextTurn) {
        turningSince = now;
        nextTurn = now + turnInterval;
        turning.front.material.map = art.right[page];
        page = (page + 1) % art.right.length;
        turning.back.material.map = art.turnBack[page];
        right.material.map = art.right[page];
        turning.model.visible = true;
      }
      if (turningSince === undefined) return false;
      const amount = THREE.MathUtils.smootherstep(now - turningSince, 0, turnDuration);
      if (amount === 1) stopTurn();
      else turning.shape(amount);
      return true;
    },
    dispose() {
      model.removeFromParent();
      for (const mesh of [...bottom.children, ...cover.children, right]) mesh.geometry.dispose();
      for (const mesh of [coverArt, left, right]) mesh.material.dispose();
      turning.dispose();
      accessories.dispose();
    }
  };
}

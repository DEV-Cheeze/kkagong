import * as THREE from '../vendor/three.module.min.js';
import { addMesh, canvasTexture, groupAt, mapped, roundedBlock } from '../scene-mesh.js';

const width = .221;
const depth = .319;
const boardY = .006;
const paperThickness = .043;
const paperBase = -.0015;
const openGutter = .029;
const openCrest = .034;
const crestPosition = .5;
const baseStackThickness = .014;
const sheetThickness = .0011;
const turnDuration = 920;
const coverDuration = 660;
const originX = -.014;
const pageSegments = 24;
const cloth = {
  red: ['#a84742', '#c56859'],
  yellow: ['#d4ac47', '#edcb69'],
  green: ['#4c724f', '#79a679'],
  blue: ['#246991', '#64a4c7']
};
let pageTextures;
let edgeTexture;
export const hardcoverBookFootprint = { halfWidth: .246, front: .192, back: .166, height: .27 };

function printTexture(width, height, paint) {
  const texture = canvasTexture(width, height, paint);
  texture.generateMipmaps = true;
  texture.minFilter = THREE.LinearMipmapLinearFilter;
  texture.magFilter = THREE.LinearFilter;
  texture.userData.linearPixels = true;
  return texture;
}

function printPages() {
  const excerpts = [
    'Morning found the room quiet. Light rested on the windowsill, and the pale grain of the floor looked finer than it had the night before. On the far side of the glass a bicycle went by. A few drops of rain shook loose from the awning as the rider turned the corner.',
    'By noon the sky had cleared. The woman at the next table folded her letter into thirds, tucked it into a green envelope, and turned back to her coffee. The clock above the door marked the hour. For a little while there was nothing else she needed to do.',
    'Outside, a small wind crossed the garden. The trees leaned toward the wall and then drew back. Someone had left a stack of empty pots beside the gate. A sparrow stood on the highest one, turning its head at every sound until the lane fell quiet again.',
    'The path ran down to the sea, passing between two low stone walls. From the hillside the water had looked still, but here the waves came in unevenly. The foam left a row of bright stones scattered along the sand. She stopped to watch the tide turn.'
  ];
  return excerpts.map((paragraph, number) => printTexture(192, 264, ctx => {
    ctx.fillStyle = '#f4e9d0';
    ctx.fillRect(0, 0, 192, 264);
    ctx.fillStyle = '#665847';
    ctx.font = '9px Georgia, serif';
    const words = [paragraph, ...[1, 2, 3].map(offset => excerpts[(number + offset) % excerpts.length])].join(' ').split(' ');
    let word = 0;
    for (let line = 0; line < 20 && word < words.length; line++) {
      const row = [words[word++]];
      while (word < words.length && ctx.measureText([...row, words[word]].join(' ')).width <= 164) row.push(words[word++]);
      const widths = row.map(text => ctx.measureText(text).width);
      const gap = row.length > 1 ? (164 - widths.reduce((sum, value) => sum + value, 0)) / (row.length - 1) : 0;
      let x = 14;
      row.forEach((text, index) => {
        ctx.fillText(text, x, 24 + line * 11);
        x += widths[index] + gap;
      });
    }
    ctx.textAlign = 'center';
    ctx.fillText(String(number + 1), 96, 251);
  }));
}

function paperEdge() {
  return edgeTexture ??= printTexture(16, 64, ctx => {
    ctx.fillStyle = '#ddd0b4';
    ctx.fillRect(0, 0, 16, 64);
    for (let y = 2; y < 64; y += 4) {
      ctx.fillStyle = y % 3 ? '#c5b497' : '#eee1c6';
      ctx.fillRect(0, y, 16, 1);
    }
  });
}

export function createHardcoverBook(parent, finish) {
  pageTextures ??= printPages();
  const [base, ribbon] = cloth[finish];
  const model = groupAt(parent);
  model.name = 'table-hardcover-book';
  const spine = groupAt(model, originX);
  const meshes = [];
  const coverMaterial = new THREE.MeshLambertMaterial({ color: base });
  const edges = mapped(paperEdge(), '#ffffff', { side: THREE.DoubleSide });
  const leftInk = mapped(pageTextures[0], '#ffffff', { flatShading: false });
  const rightInk = mapped(pageTextures[1], '#ffffff', { flatShading: false });
  const frontInk = mapped(pageTextures[1], '#ffffff', { flatShading: false });
  const backInk = mapped(pageTextures[2], '#ffffff', { side: THREE.BackSide, flatShading: false });
  const cover = groupAt(spine);
  cover.name = 'hardcover-front-cover';
  meshes.push(roundedBlock(spine, coverMaterial, width / 2, .003, 0, width + .009, .006, depth + .009, .005));
  const binding = addMesh(spine, new THREE.BoxGeometry(1, 1, depth + .009, 16, 1, 1), coverMaterial, 0, 0, 0);
  binding.name = 'hardcover-cloth-spine';
  binding.frustumCulled = false;
  meshes.push(binding);
  const bindingPositions = binding.geometry.attributes.position;
  const bindingRest = bindingPositions.clone();
  meshes.push(roundedBlock(cover, coverMaterial, width / 2, 0, 0, width + .009, .006, depth + .009, .005));
  const bookmark = roundedBlock(spine, ribbon, .033, .008, depth / 2 + .014, .014, .003, .035, .0015);
  bookmark.rotation.y = -.15;
  bookmark.name = 'hardcover-ribbon-bookmark';
  meshes.push(bookmark);

  function pageHeight(across, thickness, open) {
    const inner = THREE.MathUtils.smoothstep(across, 0, crestPosition);
    const outer = THREE.MathUtils.smoothstep(across, crestPosition, 1);
    const foreEdge = thickness + .0011;
    const contour = THREE.MathUtils.lerp(THREE.MathUtils.lerp(openGutter, openCrest, inner), foreEdge, outer);
    return THREE.MathUtils.lerp(foreEdge, contour, open);
  }

  function moveCover(open) {
    const angle = Math.PI * open;
    cover.position.y = THREE.MathUtils.lerp(boardY + paperThickness + .0039, .004, open);
    cover.rotation.z = angle;

    // Wrap the cloth between points inside both boards, following the moving cover.
    const lowerX = .003;
    const lowerY = .003;
    const dx = lowerX * (Math.cos(angle) - 1);
    const dy = cover.position.y + lowerX * Math.sin(angle) - lowerY;
    const length = Math.hypot(dx, dy);
    const normalX = -dy / length;
    const normalY = dx / length;
    const thickness = THREE.MathUtils.lerp(.006, .003, open);
    const bow = THREE.MathUtils.lerp(.0045, .0004, open);
    for (let i = 0; i < bindingPositions.count; i++) {
      const across = bindingRest.getX(i) + .5;
      const offset = bindingRest.getY(i) * thickness + Math.sin(Math.PI * across) * bow;
      bindingPositions.setXYZ(i,
        lowerX + dx * across + normalX * offset,
        lowerY + dy * across + normalY * offset,
        bindingRest.getZ(i));
    }
    bindingPositions.needsUpdate = true;
    binding.geometry.computeVertexNormals();
  }

  function makeSurface(parent, material, segments, rows = 1) {
    const mesh = addMesh(parent, new THREE.PlaneGeometry(1, 1, segments, rows), material, 0, 0, 0);
    if (material === edges) mesh.receiveShadow = false;
    mesh.frustumCulled = false;
    meshes.push(mesh);
    return mesh;
  }

  function reshape(geometry, pointAt, curl, thickness) {
    const { position, uv } = geometry.attributes;
    for (let i = 0; i < position.count; i++) {
      const [x, y, z] = pointAt(uv.getX(i), uv.getY(i));
      if (curl) {
        const bend = curl * (1 - .55 * Math.abs(x) / width);
        const sin = Math.sin(bend);
        const cos = Math.cos(bend);
        position.setXYZ(i, x * cos + y * thickness * sin, y * cos - x / thickness * sin, z);
      } else {
        position.setXYZ(i, x, y, z);
      }
    }
    position.needsUpdate = true;
    geometry.computeVertexNormals();
  }

  function stack(side, ink) {
    const root = groupAt(spine, 0, boardY);
    root.name = side < 0 ? 'hardcover-left-stack' : 'hardcover-right-stack';
    const top = makeSurface(root, ink, pageSegments, 4).geometry;
    const outer = makeSurface(root, edges, 1).geometry;
    const inner = makeSurface(root, edges, 1);
    const head = makeSurface(root, edges, pageSegments).geometry;
    const tail = makeSurface(root, edges, pageSegments).geometry;
    const underside = makeSurface(root, edges, 1);
    underside.castShadow = false;

    let lastHeight;
    let lastOpen;
    return { root, update(thickness, open) {
      if (lastHeight === thickness && lastOpen === open) return;
      lastHeight = thickness;
      lastOpen = open;
      root.scale.y = thickness;
      inner.visible = open < 1;
      // The glued edge stays at the spine while the free edge bends inward during the cover swing.
      const curl = side < 0 && open < 1 ? .14 * Math.sin(Math.PI * open) : 0;
      const surface = (geometry, pointAt) => reshape(geometry, pointAt, curl, thickness);
      const heightAt = u => pageHeight(side < 0 ? 1 - u : u, thickness, open) / thickness;
      const xAt = u => (u + (side < 0 ? -1 : 0)) * width;
      surface(top, (u, v) => [xAt(u), heightAt(u), (.5 - v) * depth]);
      const outerU = side < 0 ? 0 : 1;
      const innerU = 1 - outerU;
      const bottom = paperBase / thickness;
      const edgeHeight = (u, v) => THREE.MathUtils.lerp(bottom, heightAt(u), v);
      surface(outer, (u, v) => [xAt(outerU), edgeHeight(outerU, v), side * (.5 - u) * depth]);
      surface(inner.geometry, (u, v) => [0, edgeHeight(innerU, v), side * (u - .5) * depth]);
      surface(head, (u, v) => [xAt(1 - u), edgeHeight(1 - u, v), -depth / 2]);
      surface(tail, (u, v) => [xAt(u), edgeHeight(u, v), depth / 2]);
      surface(underside.geometry, (u, v) => [xAt(u), bottom, (v - .5) * depth]);
    } };
  }

  const left = stack(-1, leftInk);
  const right = stack(1, rightInk);
  const turning = groupAt(spine);
  turning.name = 'hardcover-turning-page';
  turning.visible = false;
  const sheet = new THREE.PlaneGeometry(width, depth, pageSegments, 4);
  frontInk.shadowSide = THREE.DoubleSide;
  const front = addMesh(turning, sheet, frontInk, 0, 0, 0);
  const sheetBack = sheet.clone();
  sheetBack.setAttribute('position', sheet.getAttribute('position'));
  sheetBack.setAttribute('normal', sheet.getAttribute('normal'));
  const backUv = sheetBack.getAttribute('uv');
  for (let i = 0; i < backUv.count; i++) backUv.setX(i, 1 - backUv.getX(i));
  const back = addMesh(turning, sheetBack, backInk, 0, 0, 0, false);
  back.receiveShadow = true;
  front.frustumCulled = back.frustumCulled = false;
  const { position, uv } = sheet.attributes;
  let openAmount = 0;
  let focused = false;
  let coverMotion;
  let leavesTurned = 2;
  let direction = 1;
  let nextTurn = Infinity;
  let turningAt;
  let lastOpen;

  function textures() {
    leftInk.map = pageTextures[leavesTurned % pageTextures.length];
    rightInk.map = pageTextures[(leavesTurned + 1) % pageTextures.length];
  }

  function stacks(open, transferred = 0) {
    const leftAmount = baseStackThickness + (leavesTurned + transferred) * sheetThickness;
    left.update(leftAmount, open);
    right.update(paperThickness - leftAmount, open);
    if (open === lastOpen) return;
    lastOpen = open;
    moveCover(open);
    // The left stack stays inside the moving board, then meets the right stack at the open gutter.
    left.root.rotation.z = cover.rotation.z - Math.PI;
    left.root.position.y = cover.position.y + THREE.MathUtils.lerp(-.0019, boardY - .004, open);
  }

  function shape(amount) {
    const angle = Math.PI * (direction > 0 ? amount : 1 - amount);
    const lift = Math.sin(Math.PI * amount);
    for (let i = 0; i < position.count; i++) {
      const across = uv.getX(i);
      const v = uv.getY(i);
      const bend = angle + .55 * lift * across;
      const pageZ = (.5 - v) * (depth - .001);
      const surface = THREE.MathUtils.lerp(right.root.scale.y, left.root.scale.y, angle / Math.PI);
      position.setXYZ(i, across * (width - .0008) * Math.cos(bend),
        boardY + .0014 + pageHeight(across, surface, 1)
          + across * width * Math.sin(bend) + .014 * v * lift * across, pageZ);
    }
    position.needsUpdate = true;
    sheet.computeVertexNormals();
  }

  function schedule(now) { nextTurn = now + 10000 + Math.random() * 10000; }

  function stopTurn() {
    turningAt = undefined;
    turning.visible = false;
    textures();
  }

  textures();
  stacks(0);
  return {
    model,
    thumbnailOpen: false,
    previewFocusDuration: 22500,
    get nextAnimationAt() { return nextTurn; },
    setOpen(open, now, allowMotion = true) {
      if (focused !== open) {
        focused = open;
        stopTurn();
        if (open) schedule(now);
        else nextTurn = Infinity;
      }
      coverMotion = allowMotion && openAmount !== Number(open) ? { from: openAmount, at: now } : null;
      if (!coverMotion) {
        openAmount = Number(open);
        stacks(openAmount);
        model.userData.tabletopPose = Math.round(openAmount * 8);
      }
    },
    animate(now, allowMotion = true) {
      if (coverMotion) {
        const amount = allowMotion ? THREE.MathUtils.smootherstep(now - coverMotion.at, 0, coverDuration) : 1;
        openAmount = THREE.MathUtils.lerp(coverMotion.from, Number(focused), amount);
        stacks(openAmount);
        model.userData.tabletopPose = Math.round(openAmount * 8);
        if (amount === 1) coverMotion = null;
        return true;
      }
      if (!focused || !allowMotion) {
        if (turningAt !== undefined) {
          stopTurn();
          stacks(openAmount);
        }
        if (focused) schedule(now);
        return false;
      }
      if (turningAt === undefined && now >= nextTurn) {
        if (leavesTurned >= 13) direction = -1;
        else if (leavesTurned <= 1) direction = 1;
        turningAt = now;
        schedule(now);
        frontInk.map = rightInk.map;
        backInk.map = leftInk.map;
        if (direction > 0) rightInk.map = pageTextures[(leavesTurned + 2) % pageTextures.length];
        else leftInk.map = pageTextures[(leavesTurned - 1) % pageTextures.length];
        turning.visible = true;
      }
      if (turningAt === undefined) return false;
      const amount = THREE.MathUtils.smootherstep(now - turningAt, 0, turnDuration);
      if (amount === 1) {
        leavesTurned += direction;
        stopTurn();
        stacks(1);
      } else {
        stacks(1, direction * amount);
        shape(amount);
      }
      model.userData.tabletopPose = 16 + leavesTurned * 8 + Math.round(amount * 7);
      return true;
    },
    dispose() {
      model.removeFromParent();
      for (const mesh of meshes) mesh.geometry.dispose();
      sheet.dispose();
      sheetBack.dispose();
      for (const material of [coverMaterial, edges, leftInk, rightInk, frontInk, backInk]) material.dispose();
    }
  };
}

import * as THREE from '../vendor/three.module.min.js';
import { addMesh, canvasTexture, groupAt, randomFrom } from '../scene-mesh.js';
import { createDrinkStraw } from './cafe-drink-straw.js';
import { buildIcedGlass, glassInnerRadius, icedGlassSides, liquidSurfaceMaterial, opticalCupMaterial } from './cafe-iced-glass.js';

export const lemonadeGlass = { bottom: .018, lip: .311, full: .283, wall: .0032 };
const { bottom, lip, wall } = lemonadeGlass;
const shell = [[.076, bottom], [.093, .025], [.106, .038], [.114, .056], [.118, .086], [.118, .118],
  [.116, .171], [.114, .223], [.111, lip - .002]];
const heel = [[0, .004], [.054, .004], [.066, .008], shell[0]];
const rim = [shell.at(-1), [.1114, lip - .0007], [.111, lip + .0004], [.109, lip + .0004], [.1078, lip - .002]];
const interior = [[0, bottom], ...shell.map(([radius, y]) => [radius - wall, y])];
const strawTip = [-.064, .464, -.070];
export const addLemonadeStraw = createDrinkStraw([-.032, bottom + .004, -.051], strawTip);
export const lemonadeTabletopSize = [Math.max(...shell.map(([radius]) => radius)) * .7, (strawTip[1] + .002) * .7];
const clear = { transparent: true, depthWrite: false };
const turn = Math.PI * 2;
const up = new THREE.Vector3(0, 1, 0);

export function lemonadeLiquidRadius(y) {
  return glassInnerRadius(shell, wall, y);
}

export function buildLemonadeGlass(parent) {
  buildIcedGlass(parent, { name: 'lemonade', sides: icedGlassSides, wall, bottom, shell, interior, heel, rim });
}

export function lemonadeMaterials() {
  const haze = canvasTexture(2, 48, ctx => {
    const depth = ctx.createLinearGradient(0, 0, 0, 48);
    depth.addColorStop(0, 'rgba(255,250,214,.19)');
    depth.addColorStop(.64, 'rgba(250,233,157,.29)');
    depth.addColorStop(1, 'rgba(238,218,123,.54)');
    ctx.fillStyle = depth;
    ctx.fillRect(0, 0, 2, 48);
  });
  const meniscus = canvasTexture(48, 48, ctx => {
    const surface = ctx.createRadialGradient(24, 24, 0, 24, 24, 24);
    surface.addColorStop(0, 'rgba(255,249,212,.16)');
    surface.addColorStop(.85, 'rgba(255,247,207,.14)');
    surface.addColorStop(.97, 'rgba(255,249,207,.44)');
    surface.addColorStop(1, 'rgba(255,247,199,.27)');
    ctx.fillStyle = surface;
    ctx.fillRect(0, 0, 48, 48);
  });
  for (const texture of [haze, meniscus]) {
    texture.magFilter = texture.minFilter = THREE.LinearFilter;
    texture.userData.linearPixels = true;
  }
  return {
    wall: opticalCupMaterial('#ffffff', .69, 2, 1.333, .034, [.025, .07, .38], { map: haze }),
    top: liquidSurfaceMaterial(meniscus, { distance: .028, absorption: [.015, .045, .22] }),
    back: new THREE.MeshLambertMaterial({ ...clear, color: '#f5e8ac', side: THREE.BackSide, opacity: .14 })
  };
}

const peelGeometry = new THREE.LatheGeometry([
  [.91, -.038], [.974, -.038], [1, -.020], [1, .020], [.974, .038], [.91, .038]
].map(([r, y]) => new THREE.Vector2(r, y)), 48);
const pulpGeometry = new THREE.CircleGeometry(.974, 48).rotateX(-Math.PI / 2);
const peel = new THREE.MeshStandardMaterial({ color: '#eac025', roughness: .66 });
let pulp;

function lemonPulpTexture() {
  const size = 96;
  const center = size / 2;
  return canvasTexture(size, size, ctx => {
    const random = randomFrom(791);
    ctx.fillStyle = 'rgba(255,244,189,.83)';
    ctx.fillRect(0, 0, size, size);
    const pulpColor = ctx.createRadialGradient(center, center, 2, center, center, 44);
    pulpColor.addColorStop(0, 'rgba(255,246,185,.68)');
    pulpColor.addColorStop(.70, 'rgba(228,180,47,.76)');
    pulpColor.addColorStop(1, 'rgba(255,224,115,.77)');
    for (let i = 0; i < 9; i++) {
      const start = i * turn / 9 + .16;
      const end = start + turn / 9;
      ctx.beginPath();
      ctx.moveTo(center + 3.2 * Math.cos(start), center + 3.2 * Math.sin(start));
      ctx.arc(center, center, 40.5, start + .022, end - .028);
      ctx.lineTo(center + 3.2 * Math.cos(end), center + 3.2 * Math.sin(end));
      ctx.closePath();
      ctx.fillStyle = pulpColor;
      ctx.fill();
      ctx.strokeStyle = 'rgba(176,130,25,.42)';
      ctx.lineWidth = .85;
      ctx.stroke();
      ctx.save();
      ctx.clip();
      for (let j = 0; j < 50; j++) {
        const angle = start + random() * (end - start);
        const radius = 7 + random() * 34;
        const x = center + Math.cos(angle) * radius;
        const y = center + Math.sin(angle) * radius;
        ctx.fillStyle = random() > .52 ? 'rgba(255,249,197,.60)' : 'rgba(188,144,35,.16)';
        ctx.fillRect(x, y, 1, 2);
      }
      ctx.restore();
    }
  });
}

function buildLemonSlices(parent) {
  pulp ??= new THREE.MeshLambertMaterial({ ...clear, map: lemonPulpTexture(), side: THREE.DoubleSide });
  const normal = new THREE.Vector3();
  const slices = [[-1.90, .060, .127, .17], [.25, .056, .069, -.12], [2.00, .052, .009, .47]].map(
    ([angle, radius, sink, tilt]) => {
      const slice = groupAt(parent);
      slice.name = 'lemon-slice';
      slice.scale.setScalar(radius);
      addMesh(slice, peelGeometry, peel, 0, 0, 0, false).receiveShadow = true;
      const flesh = addMesh(slice, pulpGeometry, pulp, 0, 0, 0, false);
      flesh.renderOrder = 19;
      flesh.receiveShadow = true;
      return { slice, angle, radius, sink, tilt };
    }
  );
  return {
    update(level, phase, motion, visible) {
      const afloat = THREE.MathUtils.smoothstep(level, bottom + .041, bottom + .172);
      for (const [index, { slice, angle, radius, sink, tilt }] of slices.entries()) {
        slice.visible = visible;
        if (!visible) continue;
        const drift = motion ? Math.sin(phase + index * 2.2) : 0;
        const x = Math.cos(angle + drift * .045);
        const z = Math.sin(angle + drift * .045);
        normal.set(x * afloat, THREE.MathUtils.lerp(1, tilt + drift * .043, afloat), z * afloat).normalize();
        const edgeHeight = radius * Math.sqrt(1 - normal.y * normal.y);
        const y = Math.max(bottom + edgeHeight + .008 + index * .006, level - sink + drift * .0022);
        const offset = THREE.MathUtils.lerp(.025, .059, afloat);
        slice.position.set(x * offset, y, z * offset);
        slice.quaternion.setFromUnitVectors(up, normal);
      }
    }
  };
}

let bubbleFinish;

function buildBubbles(parent) {
  if (!bubbleFinish) {
    const map = canvasTexture(24, 24, ctx => {
      ctx.beginPath();
      ctx.arc(12, 12, 8.4, 0, turn);
      ctx.fillStyle = 'rgba(255,253,213,.15)';
      ctx.fill();
      ctx.lineWidth = 2.5;
      ctx.strokeStyle = 'rgba(255,255,234,.78)';
      ctx.stroke();
      ctx.beginPath();
      ctx.arc(9, 8, 2.4, 0, turn);
      ctx.fillStyle = '#fffef5';
      ctx.fill();
    });
    bubbleFinish = new THREE.MeshBasicMaterial({ ...clear, map });
  }
  const random = randomFrom(620);
  const streams = [[-.047, -.028], [.042, -.034], [-.035, .043], [.036, .037], [0, -.015]];
  const bubbles = Array.from({ length: 30 }, (_, i) => {
    const [x, z] = streams[i % streams.length];
    return { x: x + (random() - .5) * .024, z: z + (random() - .5) * .024,
      phase: random(), speed: .00031 + random() * .00043, size: .0018 + random() * .0027 };
  });
  const positions = new THREE.BufferAttribute(new Float32Array(bubbles.length * 12), 3).setUsage(THREE.DynamicDrawUsage);
  const corners = [[-1, -1], [1, -1], [1, 1], [-1, 1]];
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', positions);
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(bubbles.flatMap(() => [0, 0, 1, 0, 1, 1, 0, 1]), 2));
  geometry.setIndex(bubbles.flatMap((_, i) => [0, 1, 2, 0, 2, 3].map(index => index + i * 4)));
  const mesh = addMesh(parent, geometry, bubbleFinish, 0, 0, 0, false);
  mesh.name = 'lemonade-bubbles';
  mesh.renderOrder = 20.5;
  mesh.frustumCulled = false;
  const rotation = new THREE.Quaternion();
  const parentRotation = new THREE.Quaternion();
  const right = new THREE.Vector3();
  const vertical = new THREE.Vector3();
  return {
    update(level, time, camera, motion) {
      const rise = level - bottom - .013;
      mesh.visible = rise > .010;
      if (!mesh.visible) return;
      if (camera) {
        camera.getWorldQuaternion(rotation);
        rotation.premultiply(parent.getWorldQuaternion(parentRotation).invert());
      } else rotation.identity();
      right.set(1, 0, 0).applyQuaternion(rotation);
      vertical.set(0, 1, 0).applyQuaternion(rotation);
      for (const [i, { x, z, phase, speed, size }] of bubbles.entries()) {
        const progress = (phase + (motion ? time * speed : 0)) % 1;
        const y = bottom + .006 + rise * progress;
        const drift = Math.sin(progress * 7 + phase * turn) * .004;
        const radius = size * (.59 + .41 * progress) * THREE.MathUtils.smoothstep(1 - progress, 0, .09);
        for (const [j, [u, v]] of corners.entries()) {
          const across = u * radius;
          const height = v * radius;
          positions.setXYZ(i * 4 + j, x + drift + right.x * across + vertical.x * height,
            y + right.y * across + vertical.y * height, z + right.z * across + vertical.z * height);
        }
      }
      positions.needsUpdate = true;
    },
    dispose() { geometry.dispose(); }
  };
}

export function buildLemonadeContents(parent) {
  const lemon = buildLemonSlices(parent);
  const bubbles = buildBubbles(parent);
  return {
    update(level, phase, time, camera, motion, showLemon) {
      lemon.update(level, phase, motion, showLemon);
      bubbles.update(level, time, camera, motion);
    },
    dispose() { bubbles.dispose(); }
  };
}

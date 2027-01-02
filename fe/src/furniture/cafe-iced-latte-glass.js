import * as THREE from '../vendor/three.module.min.js';
import { canvasTexture, randomFrom } from '../scene-mesh.js';
import { createDrinkStraw } from './cafe-drink-straw.js';
import { buildIcedGlass, glassInnerRadius, icedGlassSides } from './cafe-iced-glass.js';

export const icedLatteGlass = { bottom: .019, lip: .366, full: .346, wall: .0031 };
const { bottom, lip, wall } = icedLatteGlass;
const shell = [[.074, bottom], [.077, .031], [.104, lip - .002]];
const heel = [[0, .0035], [.058, .0035], [.068, .006], [.073, .011], shell[0]];
const rim = [shell.at(-1), [.1046, lip - .0007], [.1043, lip + .0004], [.1024, lip + .0004], [.1009, lip - .002]];
const interior = [[0, bottom], ...shell.map(([radius, y]) => [radius - wall, y])];
const strawTip = [-.064, .519, -.070];
export const addIcedLatteStraw = createDrinkStraw([-.032, bottom + .004, -.051], strawTip);
export const icedLatteTabletopSize = [Math.max(...rim.map(([radius]) => radius)) * .7, (strawTip[1] + .002) * .7];

export function icedLatteLiquidRadius(y) {
  return glassInnerRadius(shell, wall, y);
}

export function buildIcedLatteGlass(parent) {
  buildIcedGlass(parent, { name: 'iced-latte', sides: icedGlassSides, wall, bottom, shell, interior, heel, rim });
}

const milk = [251, 248, 236];
const milkCoffee = [220, 172, 125];
const coffee = [169, 98, 49];
const espresso = [111, 48, 19];

function wrappedNoise(columns, rows, random) {
  const values = Float32Array.from({ length: columns * rows }, random);
  const { euclideanModulo, lerp, smoothstep } = THREE.MathUtils;
  return (u, v) => {
    const x = euclideanModulo(u, 1) * columns;
    const y = v * (rows - 1);
    const col = Math.floor(x), row = Math.floor(y);
    const right = (col + 1) % columns;
    const above = Math.min(row + 1, rows - 1);
    const blendX = smoothstep(x - col, 0, 1), blendY = smoothstep(y - row, 0, 1);
    return lerp(lerp(values[row * columns + col], values[row * columns + right], blendX),
      lerp(values[above * columns + col], values[above * columns + right], blendX), blendY);
  };
}

function latteWallTexture() {
  const width = 192, height = 160;
  const random = randomFrom(596);
  const flow = wrappedNoise(8, 7, random);
  const folds = wrappedNoise(19, 13, random);
  const wisps = wrappedNoise(36, 20, random);
  const { lerp, smoothstep } = THREE.MathUtils;
  const texture = canvasTexture(width, height, ctx => {
    const image = ctx.createImageData(width, height);
    for (let y = 0; y < height; y++) {
      const level = 1 - y / (height - 1);
      const mixZone = smoothstep(level, .06, .32) * (1 - smoothstep(level, .69, .97));
      for (let x = 0; x < width; x++) {
        const u = (x + .5) / width;
        const warped = u + .24 * (flow(u, level) - .5) + .12 * level;
        const cloud = flow(warped, .16 + .72 * level);
        const fold = folds(warped + .10 * cloud, level);
        const fine = wisps(warped + .08 * fold, level);
        const depth = level + mixZone * (.53 * (cloud - .5) + .27 * (fold - .5));
        const paleMix = smoothstep(depth, .08, .46);
        const coffeeMix = smoothstep(depth, .34, .81);
        const darkMix = smoothstep(depth, .69, 1);
        const milkThread = mixZone * smoothstep(fold * .72 + fine * .28, .46, .76) * .37;
        const variation = (random() - .5) * 4 + mixZone * (fine - .5) * 11;
        const offset = (y * width + x) * 4;
        for (let channel = 0; channel < 3; channel++) {
          const pale = lerp(milk[channel], milkCoffee[channel], paleMix);
          const blended = lerp(pale, coffee[channel], coffeeMix);
          image.data[offset + channel] = lerp(lerp(blended, espresso[channel], darkMix), milk[channel], milkThread) + variation;
        }
        image.data[offset + 3] = 255;
      }
    }
    ctx.putImageData(image, 0, 0);
  });
  texture.magFilter = texture.minFilter = THREE.LinearFilter;
  texture.wrapS = THREE.RepeatWrapping;
  texture.userData.linearPixels = true;
  return texture;
}

function latteSurfaceTexture() {
  return canvasTexture(48, 48, ctx => {
    const edge = ctx.createRadialGradient(23, 22, 3, 24, 24, 24);
    edge.addColorStop(0, '#733416');
    edge.addColorStop(.81, '#863e19');
    edge.addColorStop(.95, '#b56829');
    edge.addColorStop(1, '#d88c3d');
    ctx.fillStyle = edge;
    ctx.fillRect(0, 0, 48, 48);
  });
}

export function icedLatteMaterials() {
  const top = new THREE.MeshLambertMaterial({ map: latteSurfaceTexture(), side: THREE.DoubleSide });
  top.userData.glassReflection = 'liquid';
  return { wall: new THREE.MeshLambertMaterial({ map: latteWallTexture() }), top };
}

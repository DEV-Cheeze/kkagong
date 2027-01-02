import * as THREE from '../vendor/three.module.min.js';
import { canvasTexture, randomFrom } from '../scene-mesh.js';
import { steelEnvironment } from './cafe-steel.js';

let glazeCup;

function softTexture(texture) {
  texture.magFilter = THREE.LinearFilter;
  texture.minFilter = THREE.LinearMipmapLinearFilter;
  texture.generateMipmaps = true;
  texture.userData.linearPixels = true;
  return texture;
}

function porcelainGlaze() {
  const size = 96;
  const random = randomFrom(2701);
  const glaze = softTexture(canvasTexture(size, size, ctx => {
    const image = ctx.createImageData(size, size);
    for (let y = 0; y < size; y++) {
      for (let x = 0; x < size; x++) {
        const flow = Math.sin(2 * Math.PI * (x / size + 3 * y / size));
        const fine = Math.sin(2 * Math.PI * (5 * x / size - 2 * y / size));
        const grain = random();
        const tint = 250 + 1.8 * flow + 1.4 * fine - 11 * grain ** 12;
        const offset = (y * size + x) * 4;
        image.data[offset] = tint;
        image.data[offset + 1] = tint - 2;
        image.data[offset + 2] = tint - 6;
        image.data[offset + 3] = 255;
      }
    }
    ctx.putImageData(image, 0, 0);
  }));
  const relief = softTexture(canvasTexture(size, size, ctx => {
    const image = ctx.createImageData(size, size);
    const grain = randomFrom(2702);
    for (let i = 0; i < image.data.length; i += 4) {
      const height = 179 + grain() * 34 - grain() ** 9 * 18;
      image.data[i] = image.data[i + 1] = image.data[i + 2] = height;
      image.data[i + 3] = 255;
    }
    ctx.putImageData(image, 0, 0);
  }));
  relief.colorSpace = THREE.NoColorSpace;
  const glazed = new WeakMap();
  return original => {
    if (!glazed.has(original)) {
      glazed.set(original, new THREE.MeshPhysicalMaterial({
        color: original.color, map: glaze, metalness: 0, ior: 1.5,
        roughness: .41, roughnessMap: relief, bumpMap: relief, bumpScale: .0012,
        clearcoat: .65, clearcoatRoughness: .27, envMap: steelEnvironment(), envMapIntensity: .55,
        userData: { ...original.userData, smoothLighting: true }
      }));
    }
    return glazed.get(original);
  };
}

const surfaceSize = 256;
const center = surfaceSize / 2;

function foamHeart(ctx) {
  const x = center, y = center + 4, scale = 67;
  ctx.beginPath();
  ctx.moveTo(x, y + .89 * scale);
  ctx.bezierCurveTo(x - .36 * scale, y + .59 * scale, x - 1.01 * scale, y + .30 * scale, x - .94 * scale, y - .23 * scale);
  ctx.bezierCurveTo(x - .88 * scale, y - .82 * scale, x - .33 * scale, y - .85 * scale, x, y - .35 * scale);
  ctx.bezierCurveTo(x + .25 * scale, y - .82 * scale, x + .87 * scale, y - .75 * scale, x + .94 * scale, y - .20 * scale);
  ctx.bezierCurveTo(x + 1.00 * scale, y + .29 * scale, x + .34 * scale, y + .59 * scale, x, y + .89 * scale);
  ctx.closePath();
}

function foamRosetta(ctx) {
  ctx.save();
  ctx.translate(center - 1, center + 2);
  ctx.rotate(.43);
  ctx.scale(1.22, 1.20);
  ctx.beginPath();
  const leaves = [[38, 75, 29], [19, 62, 32], [1, 50, 30], [-16, 36, 26], [-32, 23, 20]];
  for (const [y, width, lift] of leaves) {
    for (const side of [-1, 1]) {
      const reach = side < 0 ? -width * .93 : width;
      const root = y + side * 1.8;
      ctx.moveTo(0, root + 10);
      ctx.bezierCurveTo(reach * .49, root + 17, reach * .96, root + 7, reach, root - lift * .66);
      ctx.bezierCurveTo(reach * .97, root - lift, reach * .79, root - lift * .87, reach * .65, root - lift * .47);
      ctx.bezierCurveTo(reach * .42, root - lift * .12, reach * .15, root + 4, 0, root + 5);
      ctx.closePath();
    }
  }
  ctx.moveTo(-5, 67);
  ctx.bezierCurveTo(1, 30, 4, -17, -1, -48);
  ctx.bezierCurveTo(-13, -54, -8, -67, 4, -72);
  ctx.bezierCurveTo(13, -65, 13, -52, 3, -47);
  ctx.bezierCurveTo(6, -14, 4, 34, -2, 64);
  ctx.closePath();
  ctx.restore();
}

const foamDrinks = {
  chocolate: { color: '#683b2a', base: [101, 55, 39], tint: [1, .79, .60], seed: 643,
    cream: ['#f6e4ce', '#e7caaa', '#d2a47b'], outline: 'rgba(217,164,120,.35)', art: foamHeart },
  latte: { color: '#9c6337', base: [151, 89, 49], tint: [1, .79, .62], seed: 691,
    cream: ['#fff1dd', '#edd1af', '#dbac7d'], outline: 'rgba(227,179,137,.36)', art: foamHeart },
  matcha: { color: '#797a3d', base: [123, 127, 49], tint: [1, .86, .58], seed: 827,
    cream: ['#f5efd8', '#e7e2c4', '#ccc68c'], outline: 'rgba(204,197,132,.55)', art: foamRosetta }
};

function foamTexture({ base, tint, seed, cream: colors, outline, art }) {
  const random = randomFrom(seed);
  const size = surfaceSize;
  return softTexture(canvasTexture(size, size, ctx => {
    const image = ctx.createImageData(size, size);
    const { smoothstep } = THREE.MathUtils;
    for (let y = 0; y < size; y++) {
      for (let x = 0; x < size; x++) {
        const dx = (x + .5 - center) / center;
        const dy = (y + .5 - center) / center;
        const radius = Math.hypot(dx, dy);
        const angle = Math.atan2(dy, dx);
        const current = Math.sin(3 * angle + 3.6 * radius) + .35 * Math.sin(7 * angle - 2 * radius);
        const marbling = Math.sin(29 * radius + 3.2 * current);
        const foam = smoothstep(radius, .16, .48) * (1 - smoothstep(radius, .82, .97));
        const rim = smoothstep(radius, .91, .975) - smoothstep(radius, .99, 1.015);
        const grain = (random() - .5) * 5;
        const tone = foam * (9 + 8 * marbling + 4 * current) + rim * 19 + grain;
        const offset = (y * size + x) * 4;
        image.data[offset] = base[0] + tone * tint[0];
        image.data[offset + 1] = base[1] + tone * tint[1];
        image.data[offset + 2] = base[2] + tone * tint[2];
        image.data[offset + 3] = 255;
      }
    }
    ctx.putImageData(image, 0, 0);

    for (let i = 0; i < 340; i++) {
      const angle = random() * Math.PI * 2;
      const distance = (.53 + random() ** .7 * .42) * center;
      ctx.beginPath();
      ctx.arc(center + Math.cos(angle) * distance, center + Math.sin(angle) * distance,
        .25 + random() ** 2 * 1.2, 0, Math.PI * 2);
      ctx.fillStyle = i % 3 ? 'rgba(57,28,19,.27)' : 'rgba(231,165,115,.28)';
      ctx.fill();
    }

    const cream = ctx.createRadialGradient(center + 5, center + 7, 8, center, center, 72);
    cream.addColorStop(0, colors[0]);
    cream.addColorStop(.70, colors[1]);
    cream.addColorStop(1, colors[2]);
    art(ctx);
    ctx.fillStyle = cream;
    ctx.fill();
    ctx.lineWidth = 3;
    ctx.strokeStyle = outline;
    ctx.stroke();

    ctx.save();
    ctx.clip();
    for (let i = 0; i < 330; i++) {
      ctx.fillStyle = i % 2 ? 'rgba(161,111,77,.15)' : 'rgba(255,248,228,.36)';
      ctx.fillRect(center + (random() - .5) * 132, center + (random() - .5) * 134, 1, 1);
    }
    ctx.restore();
  }));
}

function americanoTexture() {
  const random = randomFrom(517);
  return softTexture(canvasTexture(surfaceSize, surfaceSize, ctx => {
    const image = ctx.createImageData(surfaceSize, surfaceSize);
    const { smoothstep } = THREE.MathUtils;
    for (let y = 0; y < surfaceSize; y++) {
      for (let x = 0; x < surfaceSize; x++) {
        const dx = (x + .5 - center) / center;
        const dy = (y + .5 - center) / center;
        const radius = Math.hypot(dx, dy);
        const angle = Math.atan2(dy, dx);
        const patches = .52 + .24 * Math.sin(angle * 3 + .8) + .19 * Math.cos(angle * 9);
        const edge = smoothstep(radius, .85 + patches * .10, .985);
        const tone = 4 * (1 - radius) + (54 + 38 * patches) * edge + (random() - .5) * 3;
        const offset = (y * surfaceSize + x) * 4;
        image.data[offset] = 48 + tone;
        image.data[offset + 1] = 24 + tone * .58;
        image.data[offset + 2] = 15 + tone * .31;
        image.data[offset + 3] = 255;
      }
    }
    ctx.putImageData(image, 0, 0);

    for (let i = 0; i < 140; i++) {
      const angle = random() * Math.PI * 2;
      const distance = (.91 + random() * .072) * center;
      ctx.beginPath();
      ctx.arc(center + Math.cos(angle) * distance, center + Math.sin(angle) * distance,
        .3 + random() ** 2 * 1.15, 0, Math.PI * 2);
      ctx.fillStyle = i % 3 ? 'rgba(55,26,14,.36)' : 'rgba(226,160,94,.37)';
      ctx.fill();
    }
  }));
}

export function hotDrinkMaterials(coffee) {
  const foam = foamDrinks[coffee];
  const roughnessMap = softTexture(canvasTexture(surfaceSize, surfaceSize, ctx => {
    const wetness = ctx.createRadialGradient(center + 22, center - 33, 10, center, center, center);
    wetness.addColorStop(0, '#555');
    wetness.addColorStop(.69, '#909090');
    wetness.addColorStop(.94, '#898989');
    wetness.addColorStop(1, '#646464');
    ctx.fillStyle = wetness;
    ctx.fillRect(0, 0, surfaceSize, surfaceSize);
    if (foam) {
      foam.art(ctx);
      ctx.fillStyle = '#e7e7e7';
      ctx.fill();
    }
  }));
  roughnessMap.colorSpace = THREE.NoColorSpace;
  const top = new THREE.MeshPhysicalMaterial({
    map: foam ? foamTexture(foam) : americanoTexture(), roughness: foam ? .68 : .46, roughnessMap, metalness: 0, ior: 1.33,
    clearcoat: foam ? .22 : .32, clearcoatRoughness: foam ? .29 : .21,
    envMap: steelEnvironment(), envMapIntensity: foam ? .33 : .48,
    userData: { smoothLighting: true }
  });
  if (!foam) top.userData.glassReflection = 'liquid';
  return {
    wall: new THREE.MeshStandardMaterial({ color: foam?.color ?? '#4b2416', roughness: .43 }),
    top,
    glazeCup: glazeCup ??= porcelainGlaze()
  };
}

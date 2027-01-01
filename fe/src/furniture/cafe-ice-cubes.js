import * as THREE from '../vendor/three.module.min.js';
import { addMesh, canvasTexture, mapped, randomFrom } from '../scene-mesh.js';
import { opticalCupMaterial } from './cafe-iced-glass.js';

function iceShape(index) {
  const geometry = new THREE.BoxGeometry(1, .79, .91, 3, 3, 3);
  const position = geometry.attributes.position;
  const corner = new THREE.Vector3(), inner = new THREE.Vector3();
  const bevel = .12;
  const half = new THREE.Vector3(.5 - bevel, .395 - bevel, .455 - bevel);
  const min = half.clone().negate();
  for (let i = 0; i < position.count; i++) {
    corner.fromBufferAttribute(position, i);
    inner.copy(corner).clamp(min, half);
    const variation = Math.sin(corner.x * 8 + corner.y * 7 - corner.z * 9 + index) * .038;
    corner.sub(inner).normalize();
    inner.addScaledVector(corner, bevel + variation);
    position.setXYZ(i, inner.x, inner.y, inner.z);
  }
  geometry.computeVertexNormals();
  return geometry;
}

const shapes = [0, 1, 2].map(iceShape);
const finishes = new Map();
const drinkIceFinishes = [];

function iceFinishes(pile) {
  if (!finishes.has(pile)) {
    const palette = ['#9ebdc1', '#b8cfd0', '#acbdc4'];
    finishes.set(pile, palette.map((tone, index) => {
      const texture = canvasTexture(16, 16, ctx => {
        ctx.fillStyle = pile ? tone : 'rgba(181,214,219,.64)';
        ctx.fillRect(0, 0, 16, 16);
        ctx.fillStyle = pile ? '#8faeb4' : 'rgba(117,169,178,.58)';
        ctx.fillRect(13, 2, 3, 14);
        ctx.fillRect(4, 14, 10, 2);
        ctx.fillStyle = pile ? '#e3eeeb' : 'rgba(246,255,252,.92)';
        ctx.fillRect(2, 1, 10, 1);
        ctx.fillRect(1, 2, 1, 6);
        ctx.fillRect(3, 3, 3, 1);
        ctx.fillStyle = pile ? '#c9dcd9' : 'rgba(236,250,245,.68)';
        const random = randomFrom(848 + index * 14);
        for (let i = 0; i < 6; i++) {
          const x = Math.floor(4 + random() * 7), y = Math.floor(4 + random() * 9);
          ctx.fillRect(x, y, 1 + i % 3, 1);
        }
      });
      return mapped(texture, '#fff', { flatShading: true, transparent: !pile, depthWrite: pile, opacity: pile ? 1 : .88 });
    }));
  }
  return finishes.get(pile);
}

function iceCube(parent, variant, size, finish, renderOrder) {
  const mesh = addMesh(parent, shapes[variant], finish, 0, 0, 0, false);
  mesh.name = 'cafe-ice-cube';
  mesh.scale.setScalar(size);
  mesh.renderOrder = renderOrder;
  return mesh;
}

export function buildCafeIceCube(parent, index, size, pile = false) {
  const variant = index % shapes.length;
  return iceCube(parent, variant, size, iceFinishes(pile)[variant], pile ? 0 : 20);
}

function filterIceTexture(texture) {
  texture.magFilter = THREE.LinearFilter;
  texture.minFilter = THREE.LinearMipmapLinearFilter;
  texture.generateMipmaps = true;
  texture.userData.linearPixels = true;
  return texture;
}

function iceHazeTexture(variant) {
  const size = 96;
  const random = randomFrom(1729 + variant * 67);
  return filterIceTexture(canvasTexture(size, size, ctx => {
    const coreX = 37 + random() * 22;
    const coreY = 35 + random() * 26;
    const haze = ctx.createRadialGradient(coreX, coreY, 2, coreX, coreY, 35);
    haze.addColorStop(0, 'rgba(224,239,248,.76)');
    haze.addColorStop(.45, 'rgba(214,233,244,.44)');
    haze.addColorStop(1, 'rgba(214,233,244,0)');
    ctx.fillStyle = 'rgba(234,247,254,.19)';
    ctx.fillRect(0, 0, size, size);
    ctx.fillStyle = haze;
    ctx.fillRect(0, 0, size, size);

    // Air trapped while the cube freezes collects around its cloudy center.
    for (let i = 0; i < 30; i++) {
      const angle = random() * Math.PI * 2;
      const spread = 5 + random() * 24;
      const radius = .4 + random() ** 2 * 1.35;
      ctx.beginPath();
      ctx.arc(coreX + Math.cos(angle) * spread, coreY + Math.sin(angle) * spread * .68, radius, 0, Math.PI * 2);
      ctx.strokeStyle = `rgba(248,253,255,${.18 + random() * .34})`;
      ctx.lineWidth = .6;
      ctx.stroke();
    }

    ctx.beginPath();
    ctx.moveTo(9 + variant * 4, 67);
    ctx.lineTo(24, 61 - variant * 5);
    ctx.lineTo(coreX - 3, coreY + 5);
    ctx.lineTo(coreX + 6, coreY - 6);
    ctx.moveTo(24, 61 - variant * 5);
    ctx.lineTo(22 + variant * 3, 50);
    ctx.strokeStyle = 'rgba(243,252,255,.34)';
    ctx.lineWidth = .85;
    ctx.lineJoin = 'round';
    ctx.stroke();

    const rim = ctx.createRadialGradient(47, 44, 32, 48, 48, 68);
    rim.addColorStop(0, 'rgba(243,252,255,0)');
    rim.addColorStop(.65, 'rgba(243,252,255,.19)');
    rim.addColorStop(1, 'rgba(243,252,255,.58)');
    ctx.fillStyle = rim;
    ctx.fillRect(0, 0, size, size);
  }));
}

function iceNormalTexture(variant) {
  const size = 64;
  const texture = canvasTexture(size, size, ctx => {
    const image = ctx.createImageData(size, size);
    for (let y = 0; y < size; y++) {
      for (let x = 0; x < size; x++) {
        const u = x / size, v = 1 - y / size;
        const waveBend = 10 * v + variant;
        const rippleBend = 19 * u + variant;
        const wave = .003 * Math.cos(27 * u + 21 * v + Math.sin(waveBend));
        const ripple = .001 * Math.cos(58 * u - 46 * v + Math.cos(rippleBend));
        const nx = -27 * wave - (58 - 19 * Math.sin(rippleBend)) * ripple;
        const ny = -(21 + 10 * Math.cos(waveBend)) * wave + 46 * ripple;
        const length = Math.hypot(nx, ny, 1);
        const offset = (y * size + x) * 4;
        image.data[offset] = 127.5 * (1 + nx / length);
        image.data[offset + 1] = 127.5 * (1 + ny / length);
        image.data[offset + 2] = 127.5 * (1 + 1 / length);
        image.data[offset + 3] = 255;
      }
    }
    ctx.putImageData(image, 0, 0);
  });
  texture.colorSpace = THREE.NoColorSpace;
  return filterIceTexture(texture);
}

export function buildDrinkIceCube(parent, index, size) {
  const variant = index % shapes.length;
  if (!drinkIceFinishes[variant]) {
    // Meltwater ripples bend both the transmitted view and reflected light.
    const finish = opticalCupMaterial('#f4fcff', .78, 1, 1.31, .074, [.045, .018, .008], {
      map: iceHazeTexture(variant), normalMap: iceNormalTexture(variant),
      flatShading: true, depthWrite: true
    });
    finish.userData.glassFresnel = { base: .30, edge: .96, power: 2.4 };
    finish.userData.glassReflection = true;
    drinkIceFinishes[variant] = finish;
  }
  const mesh = iceCube(parent, variant, size, drinkIceFinishes[variant], 20);
  mesh.receiveShadow = true;
  return mesh;
}

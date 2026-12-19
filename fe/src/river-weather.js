import * as THREE from './vendor/three.module.min.js';
import { addMesh, canvasTexture, groupAt, randomFrom } from './cafe-map.js';

const rainBands = [
  { range: [6.8, 16], counts: [212, 280], opacity: [.33, .43] },
  { range: [15, 39], counts: [338, 420], opacity: [.31, .39] },
  { range: [37, 96], counts: [334, 370], opacity: [.24, .32] }
];
const rainSpeed = 2.24;

function rainQuads(parent, count, settings, order, name) {
  const geometry = new THREE.BufferGeometry();
  const position = new THREE.BufferAttribute(new Float32Array(count * 12), 3).setUsage(THREE.DynamicDrawUsage);
  const indices = new Uint16Array(count * 6);
  for (let i = 0; i < count; i++) {
    const start = i * 4;
    indices.set([start, start + 1, start + 2, start + 2, start + 1, start + 3], i * 6);
  }
  geometry.setAttribute('position', position);
  geometry.setIndex(new THREE.BufferAttribute(indices, 1));
  const material = new THREE.MeshBasicMaterial({
    transparent: true, depthWrite: false, toneMapped: false, ...settings
  });
  const mesh = addMesh(parent, geometry, material, 0, 0, 0, false);
  mesh.name = name;
  mesh.frustumCulled = false;
  mesh.renderOrder = order;
  return { geometry, position };
}

function waterRings(heavy) {
  const opacity = heavy ? [.42, .34, .23, .12] : [.34, .27, .17, .08];
  return canvasTexture(88, 22, ctx => {
    ctx.fillStyle = '#c6dce4';
    for (const [frame, alpha] of opacity.entries()) {
      for (let y = 0; y < 22; y++) for (let x = 0; x < 22; x++) {
        const radius = Math.hypot(x - 10.5, y - 10.5);
        const rim = Math.max(0, 1 - Math.abs(radius - 8.6) / 1.13);
        const wake = Math.max(0, 1 - Math.abs(radius - 6) / .86);
        if (rim || wake) {
          ctx.globalAlpha = alpha * Math.max(rim, wake * .25);
          ctx.fillRect(frame * 22 + x, y, 1, 1);
        }
      }
    }
  });
}

export function createRiverRain(parent, { eye, waterY, bankY, overWater, heavy, seed }) {
  const rain = groupAt(parent);
  const mode = Number(heavy);
  const random = randomFrom((seed + (heavy ? 16983 : 62171)) | 1);
  const rings = [];
  const bands = rainBands.map(({ range, counts, opacity }, band) => {
    const count = counts[mode];
    const { position } = rainQuads(rain, count, {
      color: '#ecf4f8', opacity: opacity[mode], side: THREE.DoubleSide, forceSinglePass: true
    }, 11, 'river-rain-band');
    const particles = Array.from({ length: count }, (_, i) => {
      // Spread each depth band across both riverbanks and keep the near deck clear.
      const angle = ((i + random()) / count * 2 - 1) * 2.15;
      const breadth = Math.cos(angle);
      const sweep = Math.sin(angle);
      const distance = THREE.MathUtils.lerp(...range, random());
      const x = eye.x + sweep * distance;
      const z = eye.z - breadth * distance;
      const water = overWater(x, z);
      const floor = water ? waterY : bankY;
      const air = 6 + distance * (.64 + random() * .37);
      const baseSpeed = (6.3 + distance * .12 + random() * 2.3) * (heavy ? 1.48 : 1);
      const speed = baseSpeed * rainSpeed;
      const fall = air / speed;
      const length = baseSpeed * (.049 + random() * .021);
      const splash = band === 1 && distance > 18 && water && i % 2 === 0 ? .37 + random() * .29 : 0;
      const period = fall + Math.max(splash, length / speed + .013);
      const width = (.018 + distance * (.0011 + random() * .00062)) * (heavy ? 1.07 : 1) / 2;
      const driftX = (heavy ? 3.2 : 1.36) * (.85 + random() * .39) * rainSpeed;
      const driftZ = (heavy ? .79 : .36) * (.63 + random() * .61) * rainSpeed;
      const phase = period * random();
      const drop = { x, z, floor, speed, fall, period, phase, length, width, breadth, sweep, driftX, driftZ };
      if (splash) rings.push({ drop, splash, radius: .10 + random() * (heavy ? .14 : .11) });
      return drop;
    });
    return { position, particles };
  });

  const ripple = rainQuads(rain, rings.length, { map: waterRings(heavy) }, 10, 'river-impact-ripples');
  const uv = new THREE.BufferAttribute(new Float32Array(rings.length * 8), 2).setUsage(THREE.DynamicDrawUsage);
  ripple.geometry.setAttribute('uv', uv);
  rain.visible = false;

  return {
    setVisible(visible) { rain.visible = visible; },
    animate(seconds) {
      for (const { position, particles } of bands) {
        for (let i = 0; i < particles.length; i++) {
          const { x, z, floor, speed, fall, period, phase, length, width, breadth, sweep, driftX, driftZ } = particles[i];
          const age = (seconds + phase) % period;
          const remaining = Math.max(0, fall - age);
          const visibleLength = Math.max(0, length * Math.min(1, age / .085) - speed * Math.max(0, age - fall));
          const tailTime = remaining + visibleLength / speed;
          const headX = x - driftX * remaining;
          const headZ = z - driftZ * remaining;
          const tailX = x - driftX * tailTime;
          const tailZ = z - driftZ * tailTime;
          const y = floor + speed * remaining;
          const sideX = breadth * width * visibleLength / length;
          const sideZ = sweep * width * visibleLength / length;
          const start = i * 4;
          position.setXYZ(start, headX - sideX, y, headZ - sideZ);
          position.setXYZ(start + 1, headX + sideX, y, headZ + sideZ);
          position.setXYZ(start + 2, tailX - sideX * .6, y + visibleLength, tailZ - sideZ * .6);
          position.setXYZ(start + 3, tailX + sideX * .6, y + visibleLength, tailZ + sideZ * .6);
        }
        position.needsUpdate = true;
      }
      for (let i = 0; i < rings.length; i++) {
        const { drop: { x, z, fall, period, phase }, splash, radius } = rings[i];
        const wave = ((seconds + phase) % period - fall) / splash;
        const size = wave >= 0 && wave < 1 ? .031 + radius * Math.sqrt(wave) : 0;
        const frame = Math.min(3, Math.max(0, Math.floor(wave * 4)));
        const left = (frame * 22 + .5) / 88;
        const right = left + 21 / 88;
        const start = i * 4;
        const y = waterY + .009;
        ripple.position.setXYZ(start, x - size, y, z + size);
        ripple.position.setXYZ(start + 1, x + size, y, z + size);
        ripple.position.setXYZ(start + 2, x - size, y, z - size);
        ripple.position.setXYZ(start + 3, x + size, y, z - size);
        uv.setXY(start, left, 0);
        uv.setXY(start + 1, right, 0);
        uv.setXY(start + 2, left, 1);
        uv.setXY(start + 3, right, 1);
      }
      ripple.position.needsUpdate = true;
      uv.needsUpdate = true;
    }
  };
}

export function riverLightningLocation(index, seed) {
  const random = randomFrom((seed + index * 16183 + 3079) | 1);
  const headings = [0, -.96, 1.08, -.48, .57, -1.66, 1.66];
  const heading = headings[index % headings.length] + (random() - .5) * .37;
  // Positions are local to the scaled panorama sky, in front of the river and along its sides.
  const distance = 25 + random() * 34;
  return {
    index, windowZ: 0, x: Math.sin(heading) * distance, z: Math.cos(heading) * distance,
    ground: .08, distance, height: 17 + distance * .24 + random() * 5,
    width: 3.4 + distance * .127, indoor: .19 + .52 / (1 + (distance / 34) ** 2),
    seed: (seed + index * 1097 + 11947) | 1
  };
}


import * as THREE from '../../vendor/three.module.min.js';
import { canvasTexture, mapped, randomFrom } from '../../scene-mesh.js';

export function bakedCrust(base, toast, crumb, seed, laminations = false) {
  const texture = canvasTexture(96, 96, ctx => {
    const random = randomFrom(seed);
    ctx.fillStyle = base;
    ctx.fillRect(0, 0, 96, 96);
    for (let i = 0; i < 520; i++) {
      const x = random() * 96;
      const y = random() * 96;
      const radius = .4 + random() ** 3 * 6;
      ctx.fillStyle = i % 3 ? toast : crumb;
      ctx.globalAlpha = .08 + random() * .32;
      ctx.beginPath();
      ctx.ellipse(x, y, radius, radius * (.47 + random() * .46), random() * Math.PI, 0, Math.PI * 2);
      ctx.fill();
    }
    if (!laminations) return;
    for (let x = 4; x < 96; x += 4 + random() * 2.5) {
      const sway = (random() - .4) * 5;
      ctx.beginPath();
      ctx.moveTo(x - 1, 0);
      ctx.bezierCurveTo(x + sway, 27, x - sway, 65, x - 1, 96);
      ctx.strokeStyle = x % 3 < 1.4 ? crumb : toast;
      ctx.globalAlpha = .34 + random() * .30;
      ctx.lineWidth = .9 + random() * 1.1;
      ctx.stroke();
    }
  });
  return mapped(texture, '#ffffff', { flatShading: false });
}

export function pastrySurface(positions, uvs, indices) {
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  return geometry;
}

export function loafShape(rings, outline, sides = 48) {
  const positions = [];
  const uvs = [];
  const indices = [];
  const uvWidth = 2 * Math.max(...rings.map(([width]) => width));
  const uvDepth = 2 * Math.max(...rings.map(([, , depth]) => depth));
  const height = rings.at(-1)[1];
  for (const [row, [width, y, depth]] of rings.entries()) {
    for (let side = 0; side < sides; side++) {
      const [x, z] = outline(2 * Math.PI * side / sides, y / height);
      positions.push(width * x, y, depth * z);
      uvs.push(.5 + width * x * .9 / uvWidth, .43 + depth * z * .76 / uvDepth + .12 * y / height);
      if (row === rings.length - 1) continue;
      const a = row * sides + side;
      const b = row * sides + (side + 1) % sides;
      indices.push(a, a + sides, b, b, a + sides, b + sides);
    }
  }
  const bottom = positions.length / 3;
  const top = bottom + 1;
  const lastRing = bottom - sides;
  positions.push(0, rings[0][1], 0, 0, height, 0);
  uvs.push(.50, .43, .50, .55);
  for (let side = 0; side < sides; side++) {
    const next = (side + 1) % sides;
    indices.push(bottom, side, next, top, lastRing + next, lastRing + side);
  }
  return pastrySurface(positions, uvs, indices);
}

export function madeleineShape(heightScale = 1, phase = 0) {
  const rings = [
    [.053, 0, .061], [.070, .009, .078], [.081, .022, .094], [.085, .044, .099],
    [.081, .069, .092], [.067, .096, .078], [.047, .113, .059], [.028, .127, .034], [.010, .130, .012]
  ];
  return loafShape(rings.map(([width, y, depth]) => [width, y * heightScale, depth]), (angle, height) => {
    const ripple = 1 + (.055 - .020 * height) * Math.cos(8 * angle + phase)
      + .040 * Math.sin(3 * angle - phase) + .026 * Math.sin(5 * angle);
    return [Math.cos(angle) * ripple + .073 * height, Math.sin(angle) * ripple - .13 * height];
  });
}

export function financierShape() {
  return loafShape([
    [.059, 0, .084], [.069, .007, .096], [.075, .022, .101], [.079, .049, .104],
    [.079, .067, .103], [.074, .081, .098], [.064, .091, .087], [.044, .100, .069], [.021, .102, .039]
  ], (angle, height) => {
    const corner = value => Math.sign(value) * Math.abs(value) ** .41;
    const ripple = 1 + .019 * Math.sin(7 * angle + height);
    return [corner(Math.cos(angle)) * ripple, corner(Math.sin(angle)) * ripple];
  });
}

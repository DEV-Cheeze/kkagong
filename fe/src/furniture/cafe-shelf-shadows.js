import * as THREE from '../vendor/three.module.min.js';
import { blurShadowTile, captureCasters, rasterizeShadowTile } from '../shadow-raster.js';

export const shelfShadowSize = 128;
const sampleCount = 9;
const minHeight = .0008;
const lampClearance = .009;
const { smoothstep } = THREE.MathUtils;

function clipAtHeight(polygon, height, direction) {
  const result = [];
  for (let i = 0; i < polygon.length; i++) {
    const a = polygon[i];
    const b = polygon[(i + 1) % polygon.length];
    const inside = direction * (a[1] - height) >= 0;
    if (inside) result.push(a);
    if (inside === (direction * (b[1] - height) >= 0)) continue;
    const t = (height - a[1]) / (b[1] - a[1]);
    result.push([THREE.MathUtils.lerp(a[0], b[0], t), height, THREE.MathUtils.lerp(a[2], b[2], t)]);
  }
  return result;
}

function clipToTier({ world, indices }, minY, maxY) {
  let low = Infinity, high = -Infinity;
  for (let i = 1; i < world.length; i += 3) {
    low = Math.min(low, world[i]);
    high = Math.max(high, world[i]);
  }
  if (high <= minY || low >= maxY) return null;
  if (low >= minY && high <= maxY) return { world, indices };

  const clipped = [];
  for (let i = 0; i < (indices?.length ?? world.length / 3); i += 3) {
    const a = (indices ? indices[i] : i) * 3;
    const b = (indices ? indices[i + 1] : i + 1) * 3;
    const c = (indices ? indices[i + 2] : i + 2) * 3;
    if (Math.max(world[a + 1], world[b + 1], world[c + 1]) < minY
      || Math.min(world[a + 1], world[b + 1], world[c + 1]) > maxY) continue;
    const polygon = [a, b, c].map(at => [world[at], world[at + 1], world[at + 2]]);
    const slice = clipAtHeight(clipAtHeight(polygon, minY, 1), maxY, -1);
    for (let j = 1; j + 1 < slice.length; j++) clipped.push(...slice[0], ...slice[j], ...slice[j + 1]);
  }
  return clipped.length ? { world: Float32Array.from(clipped) } : null;
}

export function bakeShelfLight(display, groups, deck, lamp, size = shelfShadowSize) {
  const { y, z, width, depth } = deck;
  const casters = captureCasters(groups, mesh => mesh.castShadow && !mesh.material.transparent);
  const local = display.matrixWorld.clone().invert();
  const point = new THREE.Vector3();
  for (const { world } of casters) {
    for (let i = 0; i < world.length; i += 3) point.fromArray(world, i).applyMatrix4(local).toArray(world, i);
  }
  const contactDepth = new Float32Array(size * size).fill(-Infinity);
  const projection = new THREE.Matrix4().set(
    1 / width, 0, 0, .5,
    0, 0, 1 / depth, .5 - z / depth,
    0, -1, 0, 0,
    0, 0, 0, 1
  );
  const clipped = casters.map(mesh => clipToTier(mesh, y + minHeight, lamp.y - lampClearance)).filter(Boolean);
  const feet = casters.filter(({ world }) => {
    let bottom = Infinity;
    for (let i = 1; i < world.length; i += 3) bottom = Math.min(bottom, world[i]);
    return bottom >= y - .004 && bottom < y + .070;
  });
  rasterizeShadowTile(feet, projection, 0, contactDepth, size, size);
  const contactMask = Float32Array.from(contactDepth, height => 1 - smoothstep(-height - y, .009, .070));
  const contact = blurShadowTile(contactMask, size, width, depth, .013);

  const total = new Float32Array(size * size);
  const blocked = new Float32Array(total.length);
  const sampleMask = new Float32Array(total.length);
  const identity = new THREE.Matrix4();
  const rise = lamp.y - y;
  for (let sample = 0; sample < sampleCount; sample++) {
    const lampX = lamp.width * ((sample + .5) / sampleCount - .5);
    const cast = clipped.map(({ world, indices }) => {
      const projected = new Float32Array(world.length);
      for (let i = 0; i < world.length; i += 3) {
        const distance = rise / (lamp.y - world[i + 1]);
        projected[i] = .5 + (lampX + (world[i] - lampX) * distance) / width;
        projected[i + 1] = .5 + (lamp.z + (world[i + 2] - lamp.z) * distance - z) / depth;
        projected[i + 2] = 1;
      }
      return { world: projected, indices };
    });
    sampleMask.fill(0);
    rasterizeShadowTile(cast, identity, 0, sampleMask, size, size);
    for (let row = 0; row < size; row++) {
      const dz = z + depth * ((row + .5) / size - .5) - lamp.z;
      for (let column = 0; column < size; column++) {
        const dx = width * ((column + .5) / size - .5) - lampX;
        const distanceSquared = dx * dx + rise * rise + dz * dz;
        const emission = Math.max(0, rise * lamp.down + dz * lamp.forward);
        const energy = emission * rise / (distanceSquared * distanceSquared);
        const i = row * size + column;
        total[i] += energy;
        blocked[i] += sampleMask[i] * energy;
      }
    }
  }
  let peak = .001;
  for (const energy of total) peak = Math.max(peak, energy);
  const occlusion = Float32Array.from(blocked, (energy, i) => total[i] > .001 ? energy / total[i] : 0);
  return {
    contact,
    occlusion: blurShadowTile(occlusion, size, width, depth, .018),
    irradiance: Float32Array.from(total, energy => energy / peak),
    peak
  };
}

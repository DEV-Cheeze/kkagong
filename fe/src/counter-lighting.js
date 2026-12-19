import * as THREE from './vendor/three.module.min.js';
import { room } from './cafe-lighting.js';
import { captureCasters, rasterizeShadowTile } from './shadow-raster.js';

export const counterTop = {
  left: -4.445, split: -2.198, right: 4.445, front: -4.156, depth: 1.657,
  level: 1.182, displayLevel: .786
};
export const prepTop = { left: -3.977, right: 1.453, front: room.backZ + .827, back: room.backZ + .078 };
export const counterReflectLevel = counterTop.level + .0015;
export const counterShadowTint = [1, .96, .88];

const size = 256;
const scaleX = room.widthScale;
const worktop = (left, right, back, front, plane, slopeX, slopeZ, source) => ({
  left: left * scaleX, right: right * scaleX, low: back, high: front,
  plane, slopeX, slopeV: slopeZ, source, wall: false
});
const counterBack = counterTop.front - counterTop.depth;
const regions = [
  worktop(counterTop.split, counterTop.right, counterBack, counterTop.front, counterTop.level, .07, -.22, 'bar'),
  worktop(counterTop.left, counterTop.split, counterBack, counterTop.front, counterTop.displayLevel, -.07, -.18, 'display'),
  worktop(prepTop.left, prepTop.right, prepTop.back, prepTop.front, counterTop.level, -.10, .32, 'prep'),
  {
    left: -4.37 * scaleX, right: 1.53 * scaleX, low: 1.13, high: 3.25,
    plane: room.backZ + .084, slopeX: .105, slopeV: .92, source: 'prep', wall: true
  }
];
const atlasWidth = size * regions.length;

function projectUndersides(casters, region, slopeX, slopeV) {
  const { left, right, low, high, plane, wall } = region;
  const w = right - left, h = high - low;
  const matrix = new THREE.Matrix4();
  if (wall) {
    matrix.set(1 / w, 0, -slopeX / w, (slopeX * plane - left) / w,
      0, 1 / h, -slopeV / h, (slopeV * plane - low) / h,
      0, 0, -1, 0, 0, 0, 0, 1);
  } else {
    matrix.set(1 / w, -slopeX / w, 0, (slopeX * plane - left) / w,
      0, -slopeV / h, 1 / h, (slopeV * plane - low) / h,
      0, -1, 0, 0, 0, 0, 0, 1);
  }
  const depths = new Float32Array(size * size).fill(-Infinity);
  rasterizeShadowTile(casters, matrix, 0, depths, size, size, wall ? -Infinity : plane - .012);
  return depths;
}

function soften(values, radius, horizontal) {
  const spread = Math.ceil(radius * 2);
  const weights = Array.from({ length: spread * 2 + 1 }, (_, index) =>
    Math.exp(-.5 * ((index - spread) / radius) ** 2));
  const weight = weights.reduce((sum, value) => sum + value, 0);
  const blurred = new Float32Array(values.length);
  const step = horizontal ? 1 : size;
  const stride = horizontal ? size : 1;
  for (let line = 0; line < size; line++) {
    for (let pixel = 0; pixel < size; pixel++) {
      let total = 0;
      for (let offset = -spread; offset <= spread; offset++) {
        const tap = Math.max(0, Math.min(size - 1, pixel + offset));
        total += values[line * stride + tap * step] * weights[offset + spread];
      }
      blurred[line * stride + pixel * step] = total / weight;
    }
  }
  return blurred;
}

function blur(values, region, meters) {
  return soften(soften(values, Math.max(.65, size * meters / (region.right - region.left)), true),
    Math.max(.65, size * meters / (region.high - region.low)), false);
}

export function bakeCounterShadows(bar, display, prep) {
  const opaque = mesh => mesh.castShadow && mesh.material.isMeshLambertMaterial && !mesh.material.transparent;
  const groups = { bar, display, prep };
  const casters = Object.fromEntries(Object.entries(groups).map(([id, objects]) => [id, captureCasters(objects, opaque, true)]));
  const values = new Uint8Array(atlasWidth * size);
  for (const [tile, region] of regions.entries()) {
    const { plane, slopeX, slopeV, wall } = region;
    const meshes = casters[region.source];
    const contact = projectUndersides(meshes, region, 0, 0);
    const projected = projectUndersides(meshes, region, slopeX, slopeV);
    const { smoothstep } = THREE.MathUtils;
    const fade = (depth, near, far) => {
      const distance = -depth - plane;
      return distance < -.008 ? 0 : 1 - smoothstep(distance, near, far);
    };
    const tight = blur(Float32Array.from(contact, depth => fade(depth, .035, wall ? .23 : .21)), region, .025);
    const soft = blur(Float32Array.from(projected, depth => fade(depth, .04, wall ? .78 : 1.04)), region, wall ? .062 : .058);
    for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
      const at = y * size + x;
      values[y * atlasWidth + tile * size + x] = Math.round(255 * Math.min(.56, .47 * tight[at] + .30 * soft[at]));
    }
  }
  const texture = new THREE.DataTexture(values, atlasWidth, size, THREE.RedFormat);
  texture.minFilter = texture.magFilter = THREE.LinearFilter;
  texture.needsUpdate = true;
  return { values, texture };
}

export function sampleCounterShadow({ values }, x, y, z) {
  const { clamp, lerp } = THREE.MathUtils;
  for (const [tile, region] of regions.entries()) {
    const { left, right, low, high, plane, wall } = region;
    const v = wall ? y : z;
    if (Math.abs((wall ? z : y) - plane) > .018 || x < left || x > right || v < low || v > high) continue;
    const column = clamp(size * (x - left) / (right - left) - .5, 0, size - 1);
    const row = clamp(size * (v - low) / (high - low) - .5, 0, size - 1);
    const ix = Math.floor(column), iy = Math.floor(row);
    const at = iy * atlasWidth + tile * size + ix;
    const nextX = ix < size - 1 ? 1 : 0;
    const nextY = iy < size - 1 ? atlasWidth : 0;
    return lerp(lerp(values[at], values[at + nextX], column - ix),
      lerp(values[at + nextY], values[at + nextY + nextX], column - ix), row - iy) / 255;
  }
  return 0;
}

export const cafeCounterShadowShader = `
  uniform sampler2D cafeCounterShadow;
  uniform bool hasCafeCounterShadow;

  float counterShade(vec3 point) {
    if (!hasCafeCounterShadow || point.z > ${counterTop.front}) return 0.0;
    ${regions.map(({ left, right, low, high, plane, wall }, tile) => {
      const v = wall ? 'point.y' : 'point.z';
      const at = wall ? 'point.z' : 'point.y';
      return `if (abs(${at} - (${plane.toFixed(4)})) <= .018 && point.x >= ${left.toFixed(4)}
        && point.x <= ${right.toFixed(4)} && ${v} >= ${low.toFixed(4)} && ${v} <= ${high.toFixed(4)}) {
        vec2 uv = (vec2(point.x, ${v}) - vec2(${left.toFixed(4)}, ${low.toFixed(4)}))
          / vec2(${(right - left).toFixed(4)}, ${(high - low).toFixed(4)});
        vec2 pixel = clamp(uv * ${size}.0, vec2(.5), vec2(${size - .5}));
        return texture2D(cafeCounterShadow,
          (pixel + vec2(${tile * size}.0, 0.0)) / vec2(${atlasWidth}.0, ${size}.0)).r;
      }`;
    }).join('\n')}
    return 0.0;
  }

  vec3 applyCafeCounterShadow(vec3 rgb, vec3 position, float strength) {
    return rgb * (vec3(1.0) - strength * counterShade(position) * vec3(${counterShadowTint.map(channel => channel.toFixed(2)).join(', ')}));
  }
`;

import * as THREE from './vendor/three.module.min.js';
import { room } from './cafe-lighting.js';
import { captureCasters, rasterizeShadowTile } from './shadow-raster.js';

const size = 224;
const left = -4.24;
const bottom = -.16;
const width = 8.48;
const height = 3.58;
const directions = [[-.57, .39], [-.28, .79], [0, .52], [.28, .90], [.59, .34]];
const atlasWidth = size * directions.length;
const depthBias = .028;
const softDepth = .10;
const nearBlend = 2.6;
const farBlend = 7.2;
const skyFloor = .69;
const skyGain = .65;
const minimumBlur = .065;
const depthBlur = .13;
const { clamp, lerp, smoothstep } = THREE.MathUtils;
const grid = [42, 22, 36];
const gridMin = [left, -.08, room.frontZ - farBlend];
const gridSpan = [width, room.height + .16, farBlend];

export function captureCafeWindowCasters(groups, capture) {
  const volume = new THREE.Box3(new THREE.Vector3(left, -.1, room.frontZ - farBlend),
    new THREE.Vector3(left + width, room.height, room.frontZ + .22));
  const bounds = new THREE.Box3();
  return captureCasters(groups, mesh => {
    if (!mesh.material.depthWrite || mesh.material.transparent) return false;
    if (!mesh.geometry.boundingBox) mesh.geometry.computeBoundingBox();
    return bounds.copy(mesh.geometry.boundingBox).applyMatrix4(mesh.matrixWorld).intersectsBox(volume);
  }, true, capture);
}

export function rasterizeCafeWindowOcclusion(casters, openings) {
  const panes = openings.map(pane => ({ ...pane, left: pane.left * room.widthScale, right: pane.right * room.widthScale }));
  const depths = new Float32Array(atlasWidth * size);
  for (const [tile, [sx, sy]] of directions.entries()) {
    // Seed the depth map with the solid part of the facade. Each ray must pass through an opening.
    for (let j = 0; j < size; j++) {
      const y = bottom + (j + .5) * height / size;
      const row = j * atlasWidth + tile * size;
      for (let i = 0; i < size; i++) {
        const x = left + (i + .5) * width / size;
        const insidePane = panes.some(pane => {
          const px = x + sx * pane.z;
          const py = y + sy * pane.z;
          return px > pane.left && px < pane.right && py > pane.bottom && py < pane.top;
        });
        depths[row + i] = insidePane ? -Infinity : room.frontZ + .23;
      }
    }
    const projection = new THREE.Matrix4().set(
      1 / width, 0, -sx / width, (room.frontZ * sx - left) / width,
      0, 1 / height, -sy / height, (room.frontZ * sy - bottom) / height,
      0, 0, 1, 0,
      0, 0, 0, 1
    );
    rasterizeShadowTile(casters, projection, tile, depths, size, atlasWidth);
  }
  return bakeSkyVolume(depths);
}

function visibility(depths, tile, u, v, receiver) {
  const px = u * size - .5;
  const py = v * size - .5;
  const radius = minimumBlur + depthBlur * (room.frontZ - receiver);
  const scaleX = width / size, scaleY = height / size;
  let visible = 0;
  for (let dy = -1; dy <= 1; dy++) {
    const atY = clamp(Math.round(py + dy * radius / scaleY), 0, size - 1);
    const row = atY * atlasWidth + tile * size;
    for (let dx = -1; dx <= 1; dx++) {
      const atX = clamp(Math.round(px + dx * radius / scaleX), 0, size - 1);
      const shade = smoothstep(depths[row + atX] - receiver, depthBias, softDepth);
      visible += (2 - Math.abs(dx)) * (2 - Math.abs(dy)) * (1 - shade);
    }
  }
  return visible / 16;
}

function skyVisibility(depths, x, y, z) {
  const depth = room.frontZ - z;
  let sky = 0;
  for (const [tile, [sx, sy]] of directions.entries()) {
    const u = (x + sx * depth - left) / width;
    const v = (y + sy * depth - bottom) / height;
    if (u <= 0 || u >= 1 || v <= 0 || v >= 1) continue;
    sky += visibility(depths, tile, u, v, z);
  }
  return sky / directions.length;
}

function bakeSkyVolume(depths) {
  const [width, height, depth] = grid;
  const strides = [1, width, width * height];
  let values = new Float32Array(width * height * depth);
  for (let i = 0; i < values.length; i++) {
    const x = gridMin[0] + (i % width + .5) * gridSpan[0] / width;
    const y = gridMin[1] + (Math.floor(i / width) % height + .5) * gridSpan[1] / height;
    const z = gridMin[2] + (Math.floor(i / (width * height)) + .5) * gridSpan[2] / depth;
    values[i] = skyVisibility(depths, x, y, z);
  }
  // Blur in room space so each sampled sky direction blends into the same soft shadow.
  for (const [axis, stride] of strides.entries()) {
    const filtered = new Float32Array(values.length);
    const weights = [1, 6, 15, 20, 15, 6, 1];
    for (let i = 0; i < values.length; i++) {
      const at = Math.floor(i / stride) % grid[axis];
      let total = 0;
      for (let k = -3; k <= 3; k++) {
        total += values[i + (clamp(at + k, 0, grid[axis] - 1) - at) * stride] * weights[k + 3];
      }
      filtered[i] = total / 64;
    }
    values = filtered;
  }
  return Uint8Array.from(values, value => Math.round(value * 255));
}

export function createCafeWindowSky(samples) {
  const texture = new THREE.Data3DTexture(samples, ...grid);
  texture.format = THREE.RedFormat;
  texture.minFilter = texture.magFilter = THREE.LinearFilter;
  texture.needsUpdate = true;
  return { samples, texture };
}

function gridIndex(value, axis) {
  return clamp((value - gridMin[axis]) * grid[axis] / gridSpan[axis] - .5, 0, grid[axis] - 1);
}

export function sampleCafeWindowSky({ samples }, x, y, z, nx, ny, nz) {
  const depth = room.frontZ - z;
  if (depth < 0 || depth >= farBlend) return 1;
  const s = gridIndex(x, 0), t = gridIndex(y, 1), r = gridIndex(z, 2);
  const a = Math.floor(s), b = Math.floor(t), c = Math.floor(r);
  const nextA = Math.min(a + 1, grid[0] - 1), nextB = Math.min(b + 1, grid[1] - 1), nextC = Math.min(c + 1, grid[2] - 1);
  const sample = (x, y, z) => samples[(z * grid[1] + y) * grid[0] + x];
  const row = (y, z) => lerp(sample(a, y, z), sample(nextA, y, z), s - a);
  const low = lerp(row(b, c), row(nextB, c), t - b);
  const high = lerp(row(b, nextC), row(nextB, nextC), t - b);
  const visible = lerp(low, high, r - c) / 255;
  const facing = clamp(ny * .45 + nz * .72 - nx * x * .075, 0, 1);
  return lerp(skyFloor + skyGain * visible * (.42 + .58 * facing), 1, smoothstep(depth, nearBlend, farBlend));
}

export const cafeWindowSkyShader = `
  uniform bool hasCafeWindowSky;
  uniform highp sampler3D cafeWindowSkyAtlas;
  float sampleCafeWindowSky(vec3 position, vec3 normal) {
    float depth = ${room.frontZ} - position.z;
    if (!hasCafeWindowSky || depth < 0.0 || depth >= ${farBlend}) return 1.0;
    vec3 uv = (position - vec3(${gridMin.join(', ')})) / vec3(${gridSpan.join(', ')});
    float visible = texture(cafeWindowSkyAtlas, uv).r;
    float facing = clamp(normal.y * .45 + normal.z * .72 - normal.x * position.x * .075, 0.0, 1.0);
    return mix(${skyFloor} + ${skyGain} * visible * (.42 + .58 * facing), 1.0, smoothstep(${nearBlend}, ${farBlend}, depth));
  }
`;

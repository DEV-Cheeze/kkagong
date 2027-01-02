import * as THREE from './vendor/three.module.min.js';
import { room, worldLampBounds } from './cafe-lighting.js';
import { blurShadowTile, captureCasters, rasterizeShadowTile } from './shadow-raster.js';

const bottom = -.025;
const fadeStart = .020;
const fadeEnd = .33;
export const floorShadowTint = [1, .94, .84];
const { clamp, lerp, smoothstep } = THREE.MathUtils;
const { origin: [cafeX, , cafeZ], span: [cafeWidth, , cafeDepth] } = worldLampBounds;

function undersideHeights(meshes, region, size, slopeX = 0, slopeZ = 0) {
  const { x, z, width, depth } = region;
  // Negative height keeps the closest underside to the floor along each ray.
  const projection = new THREE.Matrix4().set(
    1 / width, -slopeX / width, 0, -x / width,
    0, -slopeZ / depth, 1 / depth, -z / depth,
    0, -1, 0, 0,
    0, 0, 0, 1
  );
  const nearest = new Float32Array(size * size).fill(-Infinity);
  rasterizeShadowTile(meshes, projection, 0, nearest, size, size);
  return nearest;
}

function rasterizeFloorShadow(region, size, furniture, frame, seam) {
  const overhead = undersideHeights([...furniture, ...frame], region, size);
  // A second projection gives the broad shade a slight inward falloff away from the storefront.
  const fromWindow = undersideHeights(furniture, region, size, 0, .38);
  const contact = new Float32Array(overhead.length);
  const broad = new Float32Array(overhead.length);
  for (let i = 0; i < overhead.length; i++) {
    contact[i] = 1 - smoothstep(-overhead[i], .06, .24);
    broad[i] = .72 * (1 - smoothstep(-overhead[i], .19, 1.62))
      + .28 * (1 - smoothstep(-fromWindow[i], .19, 1.62));
  }
  const { width, depth } = region;
  const tight = blurShadowTile(contact, size, width, depth, .115);
  const soft = blurShadowTile(broad, size, width, depth, .38);
  return Uint8Array.from(tight, (near, i) => {
    const junction = seam ? seam((i % size + .5) / size, (Math.floor(i / size) + .5) / size) : 0;
    return Math.round(255 * Math.min(.58, .44 * near + .30 * soft[i] + junction));
  });
}

export function createRoomFloorShadow(values, region, size) {
  const texture = new THREE.DataTexture(values, size, size, THREE.RedFormat, THREE.UnsignedByteType);
  texture.minFilter = texture.magFilter = THREE.LinearFilter;
  texture.needsUpdate = true;
  return { values, texture, region, size };
}

const opaque = mesh => mesh.material.isMeshLambertMaterial && !mesh.material.transparent;

export function captureCafeFloorShadow(furnishings, walls, capture) {
  const region = { x: cafeX, z: cafeZ, width: cafeWidth, depth: cafeDepth, front: room.frontZ };
  const castsFloorShadow = mesh => opaque(mesh) || (mesh.castShadow && mesh.material.isMeshStandardMaterial && !mesh.material.transparent);
  return {
    region, size: 512,
    furniture: captureCasters([furnishings], castsFloorShadow, true, capture),
    frame: captureCasters(walls, opaque, false, capture)
  };
}

export function rasterizeCafeFloorShadow({ region, size, furniture, frame }) {
  return rasterizeFloorShadow(region, size, furniture, frame);
}

export function bakeMyRoomFloorShadow(furnishings, interior, opening) {
  const { x: [left, right], z: [back, front] } = interior;
  const width = right - left, depth = front - back;
  const region = { x: left, z: back, width, depth, front };
  const jambLeft = opening.x - opening.width / 2;
  const jambRight = opening.x + opening.width / 2;
  const seam = (u, v) => {
    const x = left + u * width;
    const atDoor = smoothstep(x, jambLeft - .06, jambLeft + .06) - smoothstep(x, jambRight - .06, jambRight + .06);
    const side = 1 - smoothstep(Math.min(u, 1 - u) * width, .015, .36);
    const ahead = 1 - smoothstep((1 - v) * depth, .015, .36);
    const behind = (1 - atDoor) * (1 - smoothstep(v * depth, .015, .36));
    return .19 * side + .19 * Math.max(ahead, behind);
  };
  const values = rasterizeFloorShadow(region, 256, captureCasters([furnishings], opaque, true), [], seam);
  return createRoomFloorShadow(values, region, 256);
}

export function sampleRoomFloorShadow({ values, region, size }, worldX, y, worldZ) {
  if (y < bottom || y >= fadeEnd || worldZ > region.front) return 0;
  const u = (worldX - region.x) / region.width;
  const w = (worldZ - region.z) / region.depth;
  if (u < 0 || u > 1 || w < 0 || w > 1) return 0;
  const x = clamp(u * size - .5, 0, size - 1);
  const row = clamp(w * size - .5, 0, size - 1);
  const ix = Math.floor(x);
  const iz = Math.floor(row);
  const next = Math.min(ix + 1, size - 1);
  const lower = iz * size;
  const upper = Math.min(iz + 1, size - 1) * size;
  const a = lerp(values[lower + ix], values[lower + next], x - ix);
  const b = lerp(values[upper + ix], values[upper + next], x - ix);
  return lerp(a, b, row - iz) / 255 * (1 - smoothstep(y, fadeStart, fadeEnd));
}

export const roomFloorShadowShader = `
  uniform sampler2D roomFloorShadow;
  uniform bool hasRoomFloorShadow;
  uniform vec4 roomFloorBounds;
  uniform float roomFloorFront;

  vec3 applyRoomFloorShadow(vec3 rgb, vec3 position, float strength) {
    if (!hasRoomFloorShadow || position.y < ${bottom} || position.y >= ${fadeEnd}
      || position.z > roomFloorFront) return rgb;
    vec2 uv = (position.xz - roomFloorBounds.xy) / roomFloorBounds.zw;
    if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) return rgb;
    float shade = strength * texture2D(roomFloorShadow, uv).r * (1.0 - smoothstep(${fadeStart}, ${fadeEnd}, position.y));
    return rgb * (vec3(1.0) - shade * vec3(${floorShadowTint.map(channel => channel.toFixed(2)).join(', ')}));
  }
`;

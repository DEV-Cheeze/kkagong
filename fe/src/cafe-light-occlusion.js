import * as THREE from './vendor/three.module.min.js';
import { captureCasters, projectPerspectiveCaster, rasterizeShadowTile } from './shadow-raster.js';

const size = 192;
const tilesAcross = 8;
const atlasWidth = size * tilesAcross;
const shadowBlockSize = 4;
const near = .066;
const far = 8;
const identity = new THREE.Matrix4();
const cubeDirections = [[1, 0, 0], [-1, 0, 0], [0, 1, 0], [0, -1, 0], [0, 0, 1], [0, 0, -1]];

export function cafeLampProjectors(lamps, widthScale) {
  const faces = [];
  const sources = lamps.map(({ source, direction, outer, spill, wideSpill, scatter }) => {
    const origin = new THREE.Vector3(source[0] * widthScale, source[1], source[2]);
    const beam = new THREE.Vector3(direction[0] * widthScale, direction[1], direction[2]).normalize().toArray();
    const directions = scatter ? cubeDirections : [beam];
    // Include the faint beam edge after the room's horizontal scale changes its angle.
    const spillSlope = Math.sqrt(1 / (wideSpill ?? spill ?? outer) - 1) / widthScale;
    const halfAngle = scatter ? Math.PI / 4 + .015 : Math.max(.66, Math.atan(spillSlope) + .035);
    const scale = .5 / Math.tan(halfAngle);
    const first = faces.length;
    for (const direction of directions) {
      const forward = new THREE.Vector3(...direction);
      const camera = new THREE.PerspectiveCamera(THREE.MathUtils.radToDeg(2 * halfAngle), 1, near, far);
      camera.position.copy(origin);
      if (Math.abs(forward.y) > .96) camera.up.set(0, 0, 1);
      camera.lookAt(origin.clone().add(forward));
      camera.updateMatrixWorld();
      const right = new THREE.Vector3().setFromMatrixColumn(camera.matrixWorld, 0).multiplyScalar(scale);
      const up = new THREE.Vector3().setFromMatrixColumn(camera.matrixWorld, 1).multiplyScalar(scale);
      const frustum = new THREE.Frustum().setFromProjectionMatrix(
        new THREE.Matrix4().multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse));
      faces.push({ origin, right, up, forward, frustum });
    }
    return { first, omnidirectional: Boolean(scatter), origin };
  });
  return { faces, sources };
}

export function rasterizeCafeLampOcclusion(casters, faces) {
  for (const caster of casters) {
    const { world } = caster;
    const bounds = new THREE.Box3();
    const point = new THREE.Vector3();
    for (let i = 0; i < world.length; i += 3) bounds.expandByPoint(point.fromArray(world, i));
    caster.bounds = bounds;
  }
  const depthHeight = size * Math.ceil(faces.length / tilesAcross);
  const height = depthHeight + depthHeight / shadowBlockSize;
  const depths = new Float32Array(atlasWidth * height);
  const transforms = new Float32Array(12 * faces.length);
  faces.forEach((face, index) => {
    for (const caster of casters) {
      if (!face.frustum.intersectsBox(caster.bounds)) continue;
      const meshes = projectPerspectiveCaster(caster, face, near);
      rasterizeShadowTile(meshes, identity, index, depths, size, atlasWidth, -Infinity, true);
    }
    writeShadowBounds(depths, index, depthHeight);
    for (const [i, axis] of [face.right, face.up, face.forward].entries()) {
      transforms.set([axis.x, axis.y, axis.z, -axis.dot(face.origin)], index * 12 + i * 4);
    }
  });
  return { depths, transforms, height };
}

function writeShadowBounds(depths, face, depthHeight) {
  const tileX = face % tilesAcross * size;
  const tileY = Math.floor(face / tilesAcross) * size;
  for (let y = 0; y < size; y += shadowBlockSize) {
    const row = (depthHeight + (tileY + y) / shadowBlockSize) * atlasWidth;
    for (let x = 0; x < size; x += shadowBlockSize) {
      let nearest = 0;
      let farthest = Infinity;
      // Include every tap used by a receiver in this block, clamped to its face.
      for (let j = Math.max(0, y - 1); j < Math.min(size, y + shadowBlockSize + 2); j++) {
        const start = (tileY + j) * atlasWidth + tileX;
        for (let i = Math.max(0, x - 1); i < Math.min(size, x + shadowBlockSize + 2); i++) {
          const depth = depths[start + i];
          farthest = Math.min(farthest, depth);
          nearest = Math.max(nearest, depth);
        }
      }
      const at = row + 2 * (tileX + x) / shadowBlockSize;
      depths[at] = farthest;
      depths[at + 1] = nearest;
    }
  }
}

export function captureCafeLampCasters(groups, capture) {
  return captureCasters(groups, mesh =>
    mesh.material.depthWrite && !mesh.material.transparent &&
    (mesh.castShadow || mesh.material.isMeshLambertMaterial), true, capture);
}

export function createCafeLampOcclusion({ depths, transforms, height }, { faces, sources }) {
  // Pack four adjacent depth samples in each texel without changing the atlas data or precision.
  const texture = new THREE.DataTexture(depths, atlasWidth / 4, height, THREE.RGBAFormat, THREE.FloatType);
  const projection = new THREE.DataTexture(transforms, 3, faces.length, THREE.RGBAFormat, THREE.FloatType);
  texture.needsUpdate = projection.needsUpdate = true;
  return { depths, texture, projection, sources, faces };
}

function cubeFace(x, y, z) {
  const a = Math.abs(x), b = Math.abs(y), c = Math.abs(z);
  if (a >= b && a >= c) return x >= 0 ? 0 : 1;
  if (b >= c) return y >= 0 ? 2 : 3;
  return z >= 0 ? 4 : 5;
}

const bias = .022;
const transitionDepth = .045;
const { clamp, smoothstep } = THREE.MathUtils;

export function cafeLampVisibility(occlusion, index, x, y, z, nx, ny, nz, reflection = false) {
  if (!occlusion) return 1;
  const { first, omnidirectional, origin } = occlusion.sources[index];
  const dx = x - origin.x, dy = y - origin.y, dz = z - origin.z;
  const tile = first + (omnidirectional ? cubeFace(dx, dy, dz) : 0);
  const { right, up, forward } = occlusion.faces[tile];
  const depth = dx * forward.x + dy * forward.y + dz * forward.z;
  if (depth < near || depth >= far) return reflection && !omnidirectional ? 0 : 1;
  const u = .5 + (dx * right.x + dy * right.y + dz * right.z) / depth;
  const v = .5 + (dx * up.x + dy * up.y + dz * up.z) / depth;
  if (u < 0 || u > 1 || v < 0 || v > 1) return reflection && !omnidirectional ? 0 : 1;
  const px = u * size - .5, py = v * size - .5;
  const a = Math.floor(px), b = Math.floor(py);
  const tileX = tile % tilesAcross * size;
  const tileY = Math.floor(tile / tilesAcross) * size;
  const receiver = 1 / Math.max(near, depth - bias);
  // Soften near-coplanar depth changes before filtering the projected shadow edge.
  const feather = receiver - 1 / (depth - bias + transitionDepth);
  const normalDistance = nx * dx + ny * dy + nz * dz;
  // Offset the depth test along the receiver plane at each tap, rather than shadowing a sloped surface against itself.
  const plane = Math.sign(normalDistance) / Math.max(.32, Math.abs(normalDistance));
  const stepX = (nx * right.x + ny * right.y + nz * right.z) * plane / (size * right.lengthSq());
  const stepY = (nx * up.x + ny * up.y + nz * up.z) * plane / (size * up.lengthSq());
  let visible = 0;
  for (let j = -1; j <= 2; j++) {
    const dy = b + j - py;
    const row = (tileY + clamp(b + j, 0, size - 1)) * atlasWidth + tileX;
    const rowWeight = 1 - .5 * Math.abs(dy);
    const rowDepth = receiver + dy * stepY;
    for (let i = -1; i <= 2; i++) {
      const dx = a + i - px;
      const blocker = occlusion.depths[row + clamp(a + i, 0, size - 1)];
      const gap = rowDepth + dx * stepX - blocker;
      visible += rowWeight * (1 - .5 * Math.abs(dx)) * smoothstep(gap, -feather, 0);
    }
  }
  return visible * .25;
}

export function cafeLampOcclusionShader() {
  return `
    uniform bool hasCafeLampOcclusion;
    uniform sampler2D cafeLampOcclusionMap;
    uniform sampler2D cafeLampProjection;

    int lampCubeFace(vec3 p) {
      vec3 a = abs(p);
      if (a.x >= a.y && a.x >= a.z) return p.x >= 0.0 ? 0 : 1;
      if (a.y >= a.z) return p.y >= 0.0 ? 2 : 3;
      return p.z >= 0.0 ? 4 : 5;
    }

    vec4 lampShadowRow(int start, int tileX, int row) {
      int column = max(0, start) / 4;
      int shift = start - column * 4;
      ivec2 at = ivec2(tileX / 4 + column, row);
      vec4 first = texelFetch(cafeLampOcclusionMap, at, 0);
      if (shift == 0) return first;
      if (shift == -1) return first.xxyz;
      if (shift == -2) return first.xxxy;
      vec4 next = column < ${size / 4 - 1} ? texelFetch(cafeLampOcclusionMap, at + ivec2(1, 0), 0) : first.wwww;
      if (shift == 1) return vec4(first.yzw, next.x);
      if (shift == 2) return vec4(first.zw, next.xy);
      return vec4(first.w, next.xyz);
    }

    float cafeLampVisibility(int first, vec3 point, vec3 ray, vec3 normal, bool reflection) {
      if (!hasCafeLampOcclusion) return 1.0;
      bool spot = first >= 0;
      int face = spot ? first : -first - 1 + lampCubeFace(ray);
      vec4 across = texelFetch(cafeLampProjection, ivec2(0, face), 0);
      vec4 up = texelFetch(cafeLampProjection, ivec2(1, face), 0);
      vec4 forward = texelFetch(cafeLampProjection, ivec2(2, face), 0);
      float depth = dot(forward, vec4(point, 1.0));
      if (depth < ${near} || depth >= ${far.toFixed(1)}) return reflection && spot ? 0.0 : 1.0;
      vec2 uv = .5 + vec2(dot(across, vec4(point, 1.0)), dot(up, vec4(point, 1.0))) / depth;
      if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) return reflection && spot ? 0.0 : 1.0;
      vec2 pixel = uv * ${size.toFixed(1)} - .5;
      ivec2 lo = ivec2(floor(pixel));
      ivec2 offset = ivec2(face % ${tilesAcross}, face / ${tilesAcross}) * ${size};
      float dist = dot(normal, ray);
      vec2 slope = vec2(dot(normal, across.xyz) / dot(across.xyz, across.xyz), dot(normal, up.xyz) / dot(up.xyz, up.xyz))
        * (sign(dist) / (${size.toFixed(1)} * max(.32, abs(dist))));
      float receiver = 1.0 / max(${near}, depth - ${bias});
      float feather = receiver - 1.0 / (depth - ${bias} + ${transitionDepth});
      ivec2 block = (offset + clamp(lo, ivec2(0), ivec2(${size - 1}))) / ${shadowBlockSize};
      int boundsY = textureSize(cafeLampOcclusionMap, 0).y * ${shadowBlockSize} / ${shadowBlockSize + 1};
      vec4 bounds = texelFetch(cafeLampOcclusionMap, ivec2(block.x / 2, boundsY + block.y), 0);
      vec2 depths = block.x % 2 == 0 ? bounds.xy : bounds.zw;
      float slopeMargin = 2.0 * (abs(slope.x) + abs(slope.y)) + .00001;
      if (receiver + slopeMargin <= depths.x - feather) return 0.0;
      if (receiver - slopeMargin >= depths.y) return 1.0;
      ivec4 columns = ivec4(lo.x) + ivec4(-1, 0, 1, 2);
      vec4 dx = vec4(columns) - pixel.x;
      vec4 weightX = 1.0 - .5 * abs(dx);
      vec4 depthX = dx * slope.x;
      float visible = 0.0;
      for (int y = -1; y <= 2; y++) {
        int row = lo.y + y;
        float dy = float(row) - pixel.y;
        float weightY = 1.0 - .5 * abs(dy);
        row = clamp(row, 0, ${size - 1}) + offset.y;
        vec4 blockers = lampShadowRow(columns.x, offset.x, row);
        vec4 deltaDepth = depthX + dy * slope.y;
        vec4 taps = weightX * weightY * smoothstep(vec4(-feather), vec4(0.0), receiver + deltaDepth - blockers);
        // Keep the filter's tap order and weights identical.
        visible += taps.x;
        visible += taps.y;
        visible += taps.z;
        visible += taps.w;
      }
      return visible * .25;
    }
  `;
}

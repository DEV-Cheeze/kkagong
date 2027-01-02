import * as THREE from './vendor/three.module.min.js';

const identity = new THREE.Matrix4();
const blurKernels = new Map();

export function createCasterCapture(textures = new WeakMap()) {
  return { meshes: new WeakMap(), textures };
}

export function captureCasters(groups, canCast, alphaTest = false, capture = createCasterCapture()) {
  const meshes = [];
  const { textures } = capture;
  for (const group of groups) {
    group.updateWorldMatrix(true, true);
    group.traverse(object => {
      if (!object.isMesh || !canCast(object)) return;
      let caster = capture.meshes.get(object);
      if (!caster) {
        const positions = object.geometry.getAttribute('position');
        const world = new Float32Array(positions.count * 3);
        if (positions.isBufferAttribute && positions.array instanceof Float32Array &&
            positions.itemSize === 3 && object.matrixWorld.equals(identity)) {
          world.set(positions.array);
        } else {
          const point = new THREE.Vector3();
          for (let i = 0; i < positions.count; i++) {
            point.fromBufferAttribute(positions, i).applyMatrix4(object.matrixWorld).toArray(world, 3 * i);
          }
        }
        caster = { world, indices: object.geometry.index?.array };
        capture.meshes.set(object, caster);
      }
      const { material } = object;
      const uv = object.geometry.getAttribute('uv');
      let alpha;
      if (alphaTest && material.alphaTest > 0 && material.map && uv) {
        const { source, image, flipY } = material.map;
        let cached = textures.get(source);
        if (!cached || cached.image !== image || cached.version !== source.version) {
          let context = image?.getContext?.('2d');
          if (!context && image?.width && image?.height && !image.data) {
            const canvas = Object.assign(document.createElement('canvas'), { width: image.width, height: image.height });
            context = canvas.getContext('2d');
            context.drawImage(image, 0, 0);
          }
          cached = { image, version: source.version, data: context?.getImageData(0, 0, image.width, image.height).data };
          textures.set(source, cached);
        }
        if (cached.data) alpha = {
          uv, data: cached.data, width: image.width, height: image.height, cutoff: material.alphaTest * 255, flipY
        };
      }
      meshes.push(alpha ? { ...caster, alpha } : caster);
    });
  }
  return meshes;
}

export function serializeCasters(casters) {
  return casters.map(({ world, indices, alpha }) => ({ world, indices, alpha: alpha && { ...alpha, uv: alpha.uv.array } }));
}

export function restoreCasterUvs(casters) {
  for (const { alpha } of casters) {
    if (alpha) alpha.uv = new THREE.BufferAttribute(alpha.uv, 2);
  }
}

export function projectPerspectiveCaster({ world, indices, alpha }, { origin, right, up, forward }, near, depthScale = 1) {
  const projected = new Float32Array(world.length);
  const plane = new Float32Array(world.length);
  let inFront = 0;
  for (let i = 0; i < world.length; i += 3) {
    const x = world[i] - origin.x, y = world[i + 1] - origin.y, z = world[i + 2] - origin.z;
    const u = right.x * x + right.y * y + right.z * z;
    const v = up.x * x + up.y * y + up.z * z;
    const depth = forward.x * x + forward.y * y + forward.z * z;
    plane[i] = u;
    plane[i + 1] = v;
    plane[i + 2] = depth;
    if (depth < near) continue;
    inFront++;
    projected[i] = .5 + u / depth;
    projected[i + 1] = .5 + v / depth;
    projected[i + 2] = depthScale / depth;
  }
  if (inFront === world.length / 3) return [{ world: projected, indices, alpha }];
  if (!inFront) return [];

  const whole = [];
  const clipped = [];
  const clippedUv = [];
  const triangleCount = indices?.length ?? world.length / 3;
  for (let i = 0; i < triangleCount; i += 3) {
    const a = indices ? indices[i] : i;
    const b = indices ? indices[i + 1] : i + 1;
    const c = indices ? indices[i + 2] : i + 2;
    if (projected[a * 3 + 2] && projected[b * 3 + 2] && projected[c * 3 + 2]) {
      whole.push(a, b, c);
      continue;
    }
    if (!projected[a * 3 + 2] && !projected[b * 3 + 2] && !projected[c * 3 + 2]) continue;
    const polygon = [];
    for (const [start, end] of [[a, b], [b, c], [c, a]]) {
      const at = start * 3;
      const next = end * 3;
      const fromDepth = plane[at + 2], toDepth = plane[next + 2];
      const uv = alpha?.uv;
      if (fromDepth >= near) polygon.push([projected[at], projected[at + 1], projected[at + 2], uv?.getX(start), uv?.getY(start)]);
      if ((fromDepth >= near) === (toDepth >= near)) continue;
      const t = (near - fromDepth) / (toDepth - fromDepth);
      const { lerp } = THREE.MathUtils;
      polygon.push([.5 + lerp(plane[at], plane[next], t) / near, .5 + lerp(plane[at + 1], plane[next + 1], t) / near,
        depthScale / near, uv && lerp(uv.getX(start), uv.getX(end), t), uv && lerp(uv.getY(start), uv.getY(end), t)]);
    }
    for (let j = 1; j + 1 < polygon.length; j++) {
      for (const [u, v, depth, s, t] of [polygon[0], polygon[j], polygon[j + 1]]) {
        clipped.push(u, v, depth);
        if (alpha) clippedUv.push(s, t);
      }
    }
  }
  const meshes = [];
  if (whole.length) meshes.push({ world: projected, indices: whole, alpha });
  if (clipped.length) meshes.push({
    world: clipped,
    alpha: alpha && { ...alpha, uv: new THREE.Float32BufferAttribute(clippedUv, 2) }
  });
  return meshes;
}

export function projectShadowTile(matrix, region, light, right, up) {
  const { center, width, height } = region;
  return matrix.set(
    right.x / width, right.y / width, right.z / width, .5 - center.dot(right) / width,
    up.x / height, up.y / height, up.z / height, .5 - center.dot(up) / height,
    light.x, light.y, light.z, 0,
    0, 0, 0, 1
  );
}

function blurAxis(values, size, extent, spread, horizontal) {
  const radius = Math.ceil(spread * size / extent);
  let kernel = blurKernels.get(radius);
  if (!kernel) {
    const weights = Float64Array.from({ length: radius * 2 + 1 }, (_, i) =>
      Math.exp(-.5 * ((i - radius) * 2.65 / radius) ** 2));
    kernel = { weights, total: weights.reduce((sum, weight) => sum + weight, 0) };
    blurKernels.set(radius, kernel);
  }
  const { weights, total } = kernel;
  const result = new Float32Array(values.length);
  const step = horizontal ? 1 : size;
  const stride = horizontal ? size : 1;
  for (let line = 0; line < size; line++) {
    const start = line * stride;
    for (let cell = 0; cell < size; cell++) {
      let sum = 0;
      if (cell >= radius && cell + radius < size) {
        let sample = start + (cell - radius) * step;
        for (let tap = 0; tap < weights.length; tap++, sample += step) sum += values[sample] * weights[tap];
      } else {
        for (let offset = -radius; offset <= radius; offset++) {
          const sample = Math.max(0, Math.min(size - 1, cell + offset));
          sum += values[start + sample * step] * weights[offset + radius];
        }
      }
      result[start + cell * step] = sum / total;
    }
  }
  return result;
}

export function blurShadowTile(values, size, width, height, spread) {
  return blurAxis(blurAxis(values, size, width, spread, true), size, height, spread, false);
}

export function rasterizeShadowTile(meshes, matrix, tile, data, size, width, minY = -Infinity, perspective = false, maxDepth = Infinity) {
  const m = matrix.elements;
  const tilesAcross = width / size;
  const tileX = (tile % tilesAcross) * size;
  const tileY = Math.floor(tile / tilesAcross) * size;
  for (const { world, indices, alpha } of meshes) {
    const projected = new Float32Array(world.length);
    for (let i = 0; i < world.length; i += 3) {
      const x = world[i], y = world[i + 1], z = world[i + 2];
      projected[i] = (m[0] * x + m[4] * y + m[8] * z + m[12]) * size;
      projected[i + 1] = (m[1] * x + m[5] * y + m[9] * z + m[13]) * size;
      projected[i + 2] = m[2] * x + m[6] * y + m[10] * z;
    }
    const count = indices?.length ?? world.length / 3;
    for (let i = 0; i < count; i += 3) {
      const a = (indices ? indices[i] : i) * 3;
      const b = (indices ? indices[i + 1] : i + 1) * 3;
      const c = (indices ? indices[i + 2] : i + 2) * 3;
      if (Math.max(world[a + 1], world[b + 1], world[c + 1]) <= minY) continue;
      const ax = projected[a], ay = projected[a + 1];
      const bx = projected[b], by = projected[b + 1];
      const cx = projected[c], cy = projected[c + 1];
      const left = Math.max(0, Math.ceil(Math.min(ax, bx, cx) - .5));
      const right = Math.min(size - 1, Math.floor(Math.max(ax, bx, cx) - .5));
      const bottom = Math.max(0, Math.ceil(Math.min(ay, by, cy) - .5));
      const top = Math.min(size - 1, Math.floor(Math.max(ay, by, cy) - .5));
      if (left > right || bottom > top) continue;
      const area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
      if (Math.abs(area) < .001) continue;
      const uv = alpha?.uv;
      const ua = uv?.getX(a / 3), va = uv?.getY(a / 3);
      const ub = uv?.getX(b / 3), vb = uv?.getY(b / 3);
      const uc = uv?.getX(c / 3), vc = uv?.getY(c / 3);
      const aDepth = projected[a + 2], bDepth = projected[b + 2], cDepth = projected[c + 2];
      for (let y = bottom; y <= top; y++) {
        const py = y + .5 - ay;
        const row = (y + tileY) * width + tileX;
        for (let x = left; x <= right; x++) {
          const px = x + .5 - ax;
          const u = (px * (cy - ay) - py * (cx - ax)) / area;
          const v = (py * (bx - ax) - px * (by - ay)) / area;
          if (u < -1e-5 || v < -1e-5 || u + v > 1.00001) continue;
          const depth = aDepth * (1 - u - v) + bDepth * u + cDepth * v;
          const at = row + x;
          if (!(depth > data[at]) || depth > maxDepth) continue;
          if (alpha) {
            const s = perspective ? u * bDepth / depth : u;
            const t = perspective ? v * cDepth / depth : v;
            const tx = Math.max(0, Math.min(alpha.width - 1, Math.floor((ua + (ub - ua) * s + (uc - ua) * t) * alpha.width)));
            const textureV = va + (vb - va) * s + (vc - va) * t;
            const ty = Math.max(0, Math.min(alpha.height - 1, Math.floor((alpha.flipY === false ? textureV : 1 - textureV) * alpha.height)));
            if (alpha.data[(ty * alpha.width + tx) * 4 + 3] < alpha.cutoff) continue;
          }
          data[at] = depth;
        }
      }
    }
  }
}

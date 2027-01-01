import * as THREE from './vendor/three.module.min.js';

export function captureCasters(groups, canCast, alphaTest = false) {
  const meshes = [];
  const textures = new Map();
  for (const group of groups) {
    group.updateWorldMatrix(true, true);
    group.traverse(object => {
      if (!object.isMesh || !canCast(object)) return;
      const positions = object.geometry.getAttribute('position');
      const indices = object.geometry.index?.array;
      const world = new Float32Array(positions.count * 3);
      const point = new THREE.Vector3();
      for (let i = 0; i < positions.count; i++) {
        point.fromBufferAttribute(positions, i).applyMatrix4(object.matrixWorld).toArray(world, 3 * i);
      }
      const { material } = object;
      const uv = object.geometry.getAttribute('uv');
      let alpha;
      if (alphaTest && material.alphaTest > 0 && material.map && uv) {
        const image = material.map.image;
        if (!textures.has(image)) {
          const context = image?.getContext?.('2d');
          textures.set(image, context?.getImageData(0, 0, image.width, image.height).data);
        }
        const data = textures.get(image);
        if (data) alpha = { uv, data, width: image.width, height: image.height, cutoff: material.alphaTest * 255 };
      }
      meshes.push({ world, indices, alpha });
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
  const weights = Array.from({ length: radius * 2 + 1 }, (_, i) =>
    Math.exp(-.5 * ((i - radius) * 2.65 / radius) ** 2));
  const total = weights.reduce((sum, weight) => sum + weight, 0);
  const result = new Float32Array(values.length);
  const step = horizontal ? 1 : size;
  const stride = horizontal ? size : 1;
  for (let line = 0; line < size; line++) {
    const start = line * stride;
    for (let cell = 0; cell < size; cell++) {
      let sum = 0;
      for (let offset = -radius; offset <= radius; offset++) {
        const sample = Math.max(0, Math.min(size - 1, cell + offset));
        sum += values[start + sample * step] * weights[offset + radius];
      }
      result[start + cell * step] = sum / total;
    }
  }
  return result;
}

export function blurShadowTile(values, size, width, height, spread) {
  return blurAxis(blurAxis(values, size, width, spread, true), size, height, spread, false);
}

export function rasterizeShadowTile(meshes, matrix, tile, data, size, width, minY = -Infinity) {
  const m = matrix.elements;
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
      for (let y = bottom; y <= top; y++) {
        const py = y + .5 - ay;
        const row = y * width + tile * size;
        for (let x = left; x <= right; x++) {
          const px = x + .5 - ax;
          const u = (px * (cy - ay) - py * (cx - ax)) / area;
          const v = (py * (bx - ax) - px * (by - ay)) / area;
          if (u < -1e-5 || v < -1e-5 || u + v > 1.00001) continue;
          const depth = projected[a + 2] * (1 - u - v) + projected[b + 2] * u + projected[c + 2] * v;
          const at = row + x;
          if (!(depth > data[at])) continue;
          if (alpha) {
            const tx = Math.max(0, Math.min(alpha.width - 1, Math.floor((ua + (ub - ua) * u + (uc - ua) * v) * alpha.width)));
            const ty = Math.max(0, Math.min(alpha.height - 1, Math.floor((1 - va - (vb - va) * u - (vc - va) * v) * alpha.height)));
            if (alpha.data[(ty * alpha.width + tx) * 4 + 3] < alpha.cutoff) continue;
          }
          data[at] = depth;
        }
      }
    }
  }
}

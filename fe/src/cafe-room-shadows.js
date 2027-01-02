import * as THREE from './vendor/three.module.min.js';
import { cafeCeilingY, room } from './cafe-lighting.js';
import { blurShadowTile, captureCasters, rasterizeShadowTile } from './shadow-raster.js';

const { clamp, lerp, smoothstep } = THREE.MathUtils;
const { widthScale, halfWidth, backZ, frontZ, rear } = room;
const faces = { right: 0, left: 1, top: 2, bottom: 3, front: 4, back: 5 };
const trimFaces = ['back', 'left', 'right', 'top', 'bottom'];
const trimReach = .094;
const roomLightRays = [[0, .14], [-.32, .32], [.34, .23], [-.20, -.16], [.18, -.18]];

export const cafeRoomInterior = {
  x: [(-halfWidth + .08) * widthScale, (halfWidth - .08) * widthScale],
  z: [backZ + .08, frontZ - .115],
  ceiling: cafeCeilingY
};

export const cafeRearInterior = {
  x: [(rear.left + .07) * widthScale, (rear.right - .07) * widthScale],
  z: [backZ - rear.depth + .07, backZ + .08],
  openFront: true,
  ceiling: cafeCeilingY
};

function interiorFace(mesh, name) {
  const { geometry } = mesh;
  const { start, count } = geometry.groups[faces[name]];
  const { uv, position } = geometry.attributes;
  const vertices = new Set(geometry.index.array.slice(start, start + count));
  const corners = [];
  mesh.updateWorldMatrix(true, false);
  for (const i of vertices) {
    corners[uv.getX(i) + 2 * uv.getY(i)] = new THREE.Vector3()
      .fromBufferAttribute(position, i).applyMatrix4(mesh.matrixWorld);
  }
  const origin = corners[0];
  const across = corners[1].sub(origin);
  const up = corners[2].sub(origin);
  return { vertices, origin, across, up };
}

function paintInteriorFaces(mesh, surfaces, columns, { rows = columns, smoothLighting = false } = {}) {
  const geometry = mesh.geometry.clone();
  const sourceUV = mesh.geometry.attributes.uv;
  const { uv } = geometry.attributes;
  const width = columns * surfaces.length + 1;
  const canvas = Object.assign(document.createElement('canvas'), { width, height: rows });
  const context = canvas.getContext('2d');
  const image = context.createImageData(width, rows);
  image.data.fill(255);
  // The white gutter leaves faces outside the room at their original color.
  for (let i = 0; i < uv.count; i++) uv.setXY(i, .5 / width, .5);

  const point = new THREE.Vector3();
  for (const [tile, { face, sample }] of surfaces.entries()) {
    const { vertices, origin, across, up } = face;
    const start = 1 + tile * columns;
    for (let row = 0; row < rows; row++) {
      const v = 1 - (row + .5) / rows;
      for (let col = 0; col < columns; col++) {
        const u = (col + .5) / columns;
        point.copy(origin).addScaledVector(across, u).addScaledVector(up, v);
        const shade = sample(point, col, rows - 1 - row);
        const index = (row * width + col + start) * 4;
        image.data[index] = 255 * (1 - shade);
        image.data[index + 1] = 255 * (1 - shade * .95);
        image.data[index + 2] = 255 * (1 - shade * .88);
      }
    }
    for (const i of vertices) {
      uv.setXY(i, (start + .5 + sourceUV.getX(i) * (columns - 1)) / width,
        (.5 + sourceUV.getY(i) * (rows - 1)) / rows);
    }
  }
  context.putImageData(image, 0, 0);
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  texture.magFilter = texture.minFilter = THREE.LinearFilter;
  texture.generateMipmaps = false;

  mesh.geometry = geometry;
  mesh.material = mesh.material.clone();
  mesh.material.map = texture;
  mesh.material.userData.cafeContactShadow = true;
  if (smoothLighting) {
    mesh.material.userData.smoothLighting = true;
    texture.userData.linearPixels = true;
  }
}

function contact(distance, reach) {
  return 1 - smoothstep(distance, .014, reach);
}

function edgeDistance(value, [low, high]) {
  return Math.min(Math.abs(value - low), Math.abs(value - high));
}

function wallJunctionShade({ x, y, z }, interior, lateral, soffit) {
  const corner = lateral
    ? (interior.openFront ? Math.abs(z - interior.z[0]) : edgeDistance(z, interior.z))
    : edgeDistance(x, interior.x);
  const top = Math.abs(soffit - y);
  return .23 * contact(corner, .66) + .24 * contact(top, .59) + (interior.baseShade ?? .055) * contact(y, .36);
}

function sampleShadowTile(values, size, u, v) {
  const x = clamp(u * size - .5, 0, size - 1);
  const row = clamp(v * size - .5, 0, size - 1);
  const a = Math.floor(x), b = Math.floor(row);
  const next = Math.min(size - 1, a + 1), last = Math.min(size - 1, b + 1);
  const lower = lerp(values[b * size + a], values[b * size + next], x - a);
  const upper = lerp(values[last * size + a], values[last * size + next], x - a);
  return lerp(lower, upper, row - b);
}

function hangingPlantOcclusion(plant, wallX) {
  const size = 112;
  const { min, max } = new THREE.Box3().setFromObject(plant);
  const margin = .44;
  const bottom = min.y - margin, start = min.z - margin;
  const height = max.y - min.y + 2 * margin, width = max.z - min.z + 2 * margin;
  const inward = -Math.sign(wallX);
  const casters = captureCasters([plant], mesh => mesh.material.depthWrite && !mesh.material.transparent, true);
  const average = new Float32Array(size * size);
  // Sample nearby room light on both sides of the plant so the ambient shade has no hard direction.
  for (const [zSlope, ySlope] of roomLightRays) {
    const projection = new THREE.Matrix4().set(
      -inward * zSlope / width, 0, 1 / width, (inward * wallX * zSlope - start) / width,
      -inward * ySlope / height, 1 / height, 0, (inward * wallX * ySlope - bottom) / height,
      -inward, 0, 0, inward * wallX,
      0, 0, 0, 1
    );
    const depths = new Float32Array(size * size).fill(-Infinity);
    rasterizeShadowTile(casters, projection, 0, depths, size, size);
    for (let i = 0; i < depths.length; i++) {
      average[i] += (1 - smoothstep(Math.max(0, -depths[i]), .09, .73)) / roomLightRays.length;
    }
  }
  const smooth = blurShadowTile(average, size, width, height, .119);
  return ({ y, z }) => {
    const u = (z - start) / width, v = (y - bottom) / height;
    if (u <= 0 || u >= 1 || v <= 0 || v >= 1) return 0;
    return .42 * sampleShadowTile(smooth, size, u, v);
  };
}

function surfaceOcclusion(receiver, face, groups, reach) {
  const { origin, across, up } = face;
  const width = across.length(), height = up.length();
  const horizontal = across.clone().divideScalar(width);
  const vertical = up.clone().divideScalar(height);
  const normal = new THREE.Vector3().crossVectors(horizontal, vertical);
  const toSurface = new THREE.Matrix4().makeBasis(horizontal, vertical, normal).setPosition(origin).invert();
  const bounds = new THREE.Box3();
  const area = new THREE.Box3(new THREE.Vector3(-.32, -.32, -.005), new THREE.Vector3(width + .32, height + .32, reach));
  const transform = new THREE.Matrix4();
  const casters = captureCasters(groups, mesh => {
    if (mesh === receiver || !mesh.material.depthWrite || mesh.material.transparent) return false;
    if (!mesh.geometry.boundingBox) mesh.geometry.computeBoundingBox();
    transform.multiplyMatrices(toSurface, mesh.matrixWorld);
    return bounds.copy(mesh.geometry.boundingBox).applyMatrix4(transform).intersectsBox(area);
  }, true);
  if (!casters.length) return null;

  // Use the receiver as the depth origin so only geometry on its lit side can block a ray.
  const local = new THREE.Vector3();
  for (const { world } of casters) {
    for (let i = 0; i < world.length; i += 3) local.fromArray(world, i).applyMatrix4(toSurface).toArray(world, i);
  }
  const size = clamp(Math.ceil(Math.max(width, height) * 28), 112, 416);
  const close = new Float32Array(size * size);
  const broad = new Float32Array(close.length);
  const depths = new Float32Array(close.length);
  const projection = new THREE.Matrix4();
  for (const [xSlope, ySlope] of roomLightRays) {
    projection.set(1 / width, 0, -xSlope / width, 0,
      0, 1 / height, -ySlope / height, 0,
      0, 0, -1, 0,
      0, 0, 0, 1);
    depths.fill(-reach);
    rasterizeShadowTile(casters, projection, 0, depths, size, size, -Infinity, false, .005);
    for (let i = 0; i < depths.length; i++) {
      const distance = Math.max(0, -depths[i]);
      const near = 1 - smoothstep(distance, .025, .16);
      const shade = (1 - smoothstep(distance, .09, reach)) / roomLightRays.length;
      close[i] += shade * near;
      broad[i] += shade * (1 - near);
    }
  }
  const contactMask = blurShadowTile(close, size, width, height, .045);
  const diffuseMask = blurShadowTile(broad, size, width, height, .119);
  return (u, v) => .23 * sampleShadowTile(contactMask, size, u, v) + .27 * sampleShadowTile(diffuseMask, size, u, v);
}

export function shadeCafeWall(mesh, side, interior, lateral = false, { plants = [], objects = [], returnSide } = {}) {
  const face = interiorFace(mesh, side);
  const shadows = plants.map(plant => hangingPlantOcclusion(plant, face.origin.x));
  const occlusion = objects.length ? surfaceOcclusion(mesh, face, objects, .62) : null;
  const columns = shadows.length || occlusion ? clamp(Math.ceil(face.across.length() * 48), 144, 416) : 144;
  const rows = 144;
  const sample = (point, col, row) => {
    const junction = Math.min(.40, wallJunctionShade(point, interior, lateral, interior.ceiling));
    let visibility = 1 - junction;
    for (const shadow of shadows) visibility *= 1 - shadow(point);
    const objectShade = occlusion?.((col + .5) / columns, (row + .5) / rows) ?? 0;
    // These masks describe the same ambient light, so do not darken an area twice.
    return Math.max(1 - visibility, junction + (1 - junction) * objectShade);
  };
  const surfaces = [{ face, sample }];
  if (returnSide) {
    surfaces.push({ face: interiorFace(mesh, returnSide), sample: point => wallJunctionShade(point, interior, lateral, interior.ceiling) });
  }
  paintInteriorFaces(mesh, surfaces, columns, { rows, smoothLighting: true });
  if (returnSide || (lateral && interior.openFront)) mesh.material.userData.rearOpeningWall = true;
}

export function shadeCafeShelf(mesh, objects) {
  const face = interiorFace(mesh, 'top');
  const occlusion = surfaceOcclusion(mesh, face, objects, .38);
  if (!occlusion) return;
  const columns = Math.max(64, Math.ceil(face.across.length() * 48));
  const rows = 48;
  const sample = (_point, col, row) => occlusion((col + .5) / columns, (row + .5) / rows);
  paintInteriorFaces(mesh, [{ face, sample }], columns, { rows, smoothLighting: true });
}

function trimCasters(face, neighbours) {
  const normal = new THREE.Vector3().crossVectors(face.across, face.up).normalize();
  const plane = face.origin.dot(normal);
  const casters = [];
  for (const { bounds } of neighbours) {
    const { min, max } = bounds;
    const depth = normal.x * (normal.x >= 0 ? max.x : min.x)
      + normal.y * (normal.y >= 0 ? max.y : min.y)
      + normal.z * (normal.z >= 0 ? max.z : min.z) - plane;
    if (depth <= .004) continue;
    casters.push({ bounds, weight: .42 + .58 * smoothstep(depth, .004, .055) });
  }
  return casters;
}

function trimContactAt({ x, y, z }, casters) {
  let shade = 0;
  for (const { bounds: { min, max }, weight } of casters) {
    const dx = Math.max(0, min.x - x, x - max.x);
    const dy = Math.max(0, min.y - y, y - max.y);
    const dz = Math.max(0, min.z - z, z - max.z);
    const squared = dx * dx + dy * dy + dz * dz;
    if (squared >= trimReach * trimReach) continue;
    shade = Math.max(shade, weight * contact(Math.sqrt(squared), trimReach));
  }
  return .32 * shade;
}

export function shadeRoomTrim(groups, plaster = [], {
  interior = cafeRoomInterior, sides: trimSides = trimFaces, resolution = 96
} = {}) {
  const receivers = new Map(plaster.map(part => [part.mesh, part]));
  for (const group of groups) {
    group.updateWorldMatrix(true, true);
    group.traverse(mesh => {
      if (mesh.isMesh && mesh.geometry.type === 'BoxGeometry' && !mesh.material.map && !receivers.has(mesh)) {
        receivers.set(mesh, { mesh, sides: trimSides });
      }
    });
  }
  const parts = [...receivers.values()].map(part => {
    part.mesh.updateWorldMatrix(true, false);
    return { ...part, bounds: new THREE.Box3().setFromObject(part.mesh) };
  });
  for (const part of parts) {
    const { mesh, sides, wall } = part;
    const vicinity = part.bounds.clone().expandByScalar(trimReach);
    const neighbours = parts.filter(other => other !== part && vicinity.intersectsBox(other.bounds));
    const surfaces = [];
    for (const side of sides) {
      const face = interiorFace(mesh, side);
      const casters = trimCasters(face, neighbours);
      if (!wall && !casters.length) continue;
      const sample = point => {
        const ambient = wall ? wallJunctionShade(point, interior, wall.lateral, wall.top) : 0;
        return Math.min(.43, ambient + trimContactAt(point, casters));
      };
      surfaces.push({ face, sample });
    }
    if (surfaces.length) paintInteriorFaces(mesh, surfaces, wall ? 144 : resolution, { smoothLighting: Boolean(wall) });
  }
}

export function shadeCafeBeam(beam, trim) {
  const { ceiling, x: wallX, z: wallZ } = cafeRoomInterior;
  beam.updateWorldMatrix(true, false);
  const trimJoin = new THREE.Box3().setFromObject(beam).min.y;
  for (const [mesh, joint, reach, strength] of [[beam, ceiling, .28, .23], [trim, trimJoin, .067, .13]]) {
    const surfaces = ['right', 'left', 'bottom', 'front', 'back'].map(side => ({
      face: interiorFace(mesh, side),
      sample({ x, y, z }) {
        const wall = Math.min(edgeDistance(x, wallX), edgeDistance(z, wallZ));
        const joinShade = side === 'bottom' ? .032 : strength * contact(Math.abs(joint - y), reach);
        return Math.min(.38, joinShade + .18 * contact(wall, .47));
      }
    }));
    paintInteriorFaces(mesh, surfaces, 168, { rows: 64 });
  }
}

function ceilingFootprint(casters, face, size, shiftX, shiftZ, reach) {
  const { origin: { x, y, z }, across: { x: width }, up: { z: depth } } = face;
  // Project from inside the café and retain the part of each fixture nearest the ceiling.
  const projection = new THREE.Matrix4().set(
    1 / width, -shiftX / width, 0, (shiftX * y - x) / width,
    0, -shiftZ / depth, 1 / depth, (shiftZ * y - z) / depth,
    0, 1, 0, 0,
    0, 0, 0, 1
  );
  const nearest = new Float32Array(size * size).fill(-Infinity);
  rasterizeShadowTile(casters, projection, 0, nearest, size, size, y - reach);
  return Float32Array.from(nearest, level => contact(Math.max(0, y - level), reach));
}

function shadeCeiling(mesh, interior, size, casters, seamDistance) {
  const face = interiorFace(mesh, 'bottom');
  const width = face.across.x;
  const depth = face.up.z;
  const contactMask = blurShadowTile(ceilingFootprint(casters, face, size, 0, 0, .48), size, width, depth, .22);
  const fromFront = ceilingFootprint(casters, face, size, .34, -.57, .98);
  const fromBack = ceilingFootprint(casters, face, size, -.29, .49, .98);
  const broad = Float32Array.from(fromFront, (value, i) => .62 * value + .38 * fromBack[i]);
  const softMask = blurShadowTile(broad, size, width, depth, .29);
  const sample = ({ x, z }, col, row) => {
    const seam = seamDistance ? seamDistance(x, z) : Math.min(edgeDistance(x, interior.x), edgeDistance(z, interior.z));
    const pixel = row * size + col;
    return Math.min(.43, .26 * contact(seam, .65) + .26 * contactMask[pixel] + .27 * softMask[pixel]);
  };
  paintInteriorFaces(mesh, [{ face, sample }], size, { smoothLighting: true });
}

function ceilingCasters(fixtures, ceilingMeshes) {
  return captureCasters([fixtures], mesh =>
    !ceilingMeshes.includes(mesh) && mesh.material.isMeshLambertMaterial && !mesh.material.transparent);
}

export function shadeCafeCeilings(fixtures, main, rear) {
  const casters = ceilingCasters(fixtures, [main, rear]);
  const [back, front] = cafeRoomInterior.z;
  const [left, right] = cafeRearInterior.x;
  const rearBack = cafeRearInterior.z[0];
  // The two slabs share an opening, so only the actual perimeter casts a seam.
  const seamDistance = (x, z) => Math.min(
    Math.abs(front - z),
    Math.hypot(edgeDistance(x, cafeRoomInterior.x), Math.max(0, back - z)),
    Math.hypot(z - back, Math.max(0, Math.min(x - left, right - x))),
    Math.hypot(edgeDistance(x, cafeRearInterior.x), Math.max(0, z - back)),
    Math.hypot(z - rearBack, Math.max(0, left - x, x - right))
  );
  shadeCeiling(main, cafeRoomInterior, 512, casters, seamDistance);
  shadeCeiling(rear, cafeRearInterior, 192, casters, seamDistance);
}

export function shadeRoomCeiling(fixtures, ceiling, interior) {
  shadeCeiling(ceiling, interior, 192, ceilingCasters(fixtures, [ceiling]));
}

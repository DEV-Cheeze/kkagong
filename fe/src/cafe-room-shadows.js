import * as THREE from './vendor/three.module.min.js';
import { room } from './cafe-lighting.js';
import { blurShadowTile, captureCasters, rasterizeShadowTile } from './shadow-raster.js';

const { smoothstep } = THREE.MathUtils;
const { widthScale, halfWidth, backZ, frontZ, height, rear } = room;
const faces = { right: 0, left: 1, top: 2, bottom: 3, front: 4, back: 5 };
const trimFaces = ['back', 'left', 'right', 'top', 'bottom'];
const trimReach = .094;

export const cafeRoomInterior = {
  x: [(-halfWidth + .08) * widthScale, (halfWidth - .08) * widthScale],
  z: [backZ + .08, frontZ - .115],
  ceiling: height - .015
};

export const cafeRearInterior = {
  x: [(rear.left + .07) * widthScale, (rear.right - .07) * widthScale],
  z: [backZ - rear.depth + .07, backZ + .08],
  ceiling: rear.height - .0195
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
  const corner = lateral ? edgeDistance(z, interior.z) : edgeDistance(x, interior.x);
  const top = Math.abs(soffit - y);
  return .23 * contact(corner, .66) + .24 * contact(top, .59) + (interior.baseShade ?? .055) * contact(y, .36);
}

export function shadeCafeWall(mesh, side, interior, lateral = false, soffit = interior.ceiling) {
  const face = interiorFace(mesh, side);
  const sample = point => Math.min(.40, wallJunctionShade(point, interior, lateral, soffit));
  paintInteriorFaces(mesh, [{ face, sample }], 144, { smoothLighting: true });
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

function shadeCeiling(mesh, interior, size, casters) {
  const face = interiorFace(mesh, 'bottom');
  const width = face.across.x;
  const depth = face.up.z;
  const contactMask = blurShadowTile(ceilingFootprint(casters, face, size, 0, 0, .48), size, width, depth, .22);
  const fromFront = ceilingFootprint(casters, face, size, .34, -.57, .98);
  const fromBack = ceilingFootprint(casters, face, size, -.29, .49, .98);
  const broad = Float32Array.from(fromFront, (value, i) => .62 * value + .38 * fromBack[i]);
  const softMask = blurShadowTile(broad, size, width, depth, .29);
  const sample = ({ x, z }, col, row) => {
    const seam = Math.min(edgeDistance(x, interior.x), edgeDistance(z, interior.z));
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
  shadeCeiling(main, cafeRoomInterior, 512, casters);
  shadeCeiling(rear, cafeRearInterior, 192, casters);
}

export function shadeRoomCeiling(fixtures, ceiling, interior) {
  shadeCeiling(ceiling, interior, 192, ceilingCasters(fixtures, [ceiling]));
}

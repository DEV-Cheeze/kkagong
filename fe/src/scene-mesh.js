import * as THREE from './vendor/three.module.min.js';
import { mergeGeometries } from './vendor/BufferGeometryUtils.js';

const unitBox = new THREE.BoxGeometry();
const yAxis = new THREE.Vector3(0, 1, 0);
const materials = new Map();
const outlinedMaterials = new WeakMap();
const solidColors = new WeakSet();
const depthOffsetMaterials = new WeakMap();
const cylinderGeometries = new Map();

function randomFrom(seed) {
  return () => {
    seed ^= seed << 13;
    seed ^= seed >>> 17;
    seed ^= seed << 5;
    return (seed >>> 0) / 4294967296;
  };
}

function canvasTexture(width, height, draw, contextOptions) {
  const canvas = Object.assign(document.createElement('canvas'), { width, height });
  const ctx = canvas.getContext('2d', contextOptions);
  ctx.imageSmoothingEnabled = false;
  draw(ctx);
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  texture.magFilter = THREE.NearestFilter;
  texture.minFilter = THREE.NearestFilter;
  texture.generateMipmaps = false;
  return texture;
}

function material(color) {
  if (typeof color !== 'string') return color;
  if (!materials.has(color)) {
    const solid = new THREE.MeshLambertMaterial({ color, flatShading: true });
    materials.set(color, solid);
    solidColors.add(solid);
  }
  return materials.get(color);
}

function mapped(map, color = '#ffffff', settings = {}) {
  return new THREE.MeshLambertMaterial({ map, color, flatShading: true, ...settings });
}

function addMesh(parent, geometry, color, x, y, z, shadow = true) {
  const mesh = new THREE.Mesh(geometry, material(color));
  mesh.position.set(x, y, z);
  mesh.castShadow = shadow;
  mesh.receiveShadow = shadow;
  parent.add(mesh);
  return mesh;
}

export function offsetMeshDepth(mesh, units) {
  const material = mesh.material;
  if (!depthOffsetMaterials.has(material)) depthOffsetMaterials.set(material, new Map());
  const offsets = depthOffsetMaterials.get(material);
  if (!offsets.has(units)) {
    const offset = material.clone();
    offset.polygonOffset = true;
    offset.polygonOffsetUnits = units;
    offsets.set(units, offset);
  }
  mesh.material = offsets.get(units);
  return mesh;
}

function box(parent, color, x, y, z, w, h, d, shadow = true) {
  const mesh = addMesh(parent, unitBox, color, x, y, z, shadow);
  mesh.scale.set(w, h, d);
  return mesh;
}

function cylinder(parent, color, x, y, z, radius, height, sides = 14, bottom = radius, shadow = true) {
  const key = [radius, bottom, height, sides].join('/');
  if (!cylinderGeometries.has(key)) {
    cylinderGeometries.set(key, new THREE.CylinderGeometry(radius, bottom, height, sides, 1));
  }
  return addMesh(parent, cylinderGeometries.get(key), color, x, y, z, shadow);
}

function rod(parent, color, from, to, width, sides = 5, shadow = true) {
  const a = new THREE.Vector3(...from);
  const b = new THREE.Vector3(...to);
  const span = b.clone().sub(a);
  const center = a.addScaledVector(span, .5);
  const mesh = cylinder(parent, color, center.x, center.y, center.z, width, 1, sides, width, shadow);
  mesh.scale.y = span.length();
  mesh.quaternion.setFromUnitVectors(yAxis, span.normalize());
  return mesh;
}

function plane(parent, color, x, y, z, w, h, shadow = false) {
  const mesh = addMesh(parent, new THREE.PlaneGeometry(w, h), color, x, y, z, shadow);
  return mesh;
}

function groupAt(parent, x = 0, y = 0, z = 0, yaw = 0) {
  const group = new THREE.Group();
  group.position.set(x, y, z);
  group.rotation.y = yaw;
  parent.add(group);
  return group;
}

export function tagOutlineMeshes(group, id) {
  group.traverse(mesh => {
    if (mesh.isMesh) mesh.userData.outlineId = id;
  });
}

export function tagPropContours(group, { staticModel = false } = {}) {
  group.traverse(mesh => {
    if (!mesh.isMesh) return;
    const { material } = mesh;
    if (!(material.isMeshLambertMaterial || material.isMeshStandardMaterial) || material.transparent ||
      !material.depthWrite || material.userData.independentExposure || material.userData.ceramicShadow ||
      material.userData.propContour) return;
    // Preserve material references on moving parts while keeping cached colors local to outlined props.
    if (staticModel || solidColors.has(material)) {
      if (!outlinedMaterials.has(material)) {
        const outlined = material.clone();
        outlined.userData.propContour = true;
        outlinedMaterials.set(material, outlined);
      }
      mesh.material = outlinedMaterials.get(material);
    } else material.userData.propContour = true;
  });
}

// Keep material groups independent so rotating the camera can reveal complete walls.
function batch(group, outlineItems = []) {
  const outlineSlots = new Map(outlineItems.map(({ id }, index) => [id, index + 1]));
  group.updateWorldMatrix(true, true);
  const parentInverse = group.matrixWorld.clone().invert();
  const sets = new Map();
  group.traverse(child => {
    if (!child.isMesh) return;
    const key = [child.material.id, child.castShadow, child.receiveShadow, child.renderOrder, child.layers.mask].join('/');
    if (!sets.has(key)) sets.set(key, {
      material: child.material, castShadow: child.castShadow, receiveShadow: child.receiveShadow,
      renderOrder: child.renderOrder, layers: child.layers.mask, geometries: [], slots: []
    });
    const geometry = child.geometry.clone();
    geometry.applyMatrix4(new THREE.Matrix4().multiplyMatrices(parentInverse, child.matrixWorld));
    const entry = sets.get(key);
    entry.geometries.push(geometry);
    entry.slots.push(outlineSlots.get(child.userData.outlineId) ?? 0);
  });
  group.clear();
  for (const data of sets.values()) {
    let material = data.material;
    if (data.slots.some(Boolean)) {
      // Store the outline slot per vertex so a highlight adds no draw calls.
      for (const [index, piece] of data.geometries.entries()) {
        const ids = new Float32Array(piece.getAttribute('position').count).fill(data.slots[index]);
        piece.setAttribute('outlineSlot', new THREE.BufferAttribute(ids, 1));
      }
      material = material.clone();
      material.userData.outlineSlots = true;
    }
    const geometry = mergeBatchGeometry(data.geometries);
    for (const piece of data.geometries) piece.dispose();
    const mesh = new THREE.Mesh(geometry, material);
    mesh.castShadow = data.castShadow;
    mesh.receiveShadow = data.receiveShadow;
    mesh.renderOrder = data.renderOrder;
    mesh.layers.mask = data.layers;
    group.add(mesh);
  }
}

function mergeBatchGeometry(pieces) {
  if (!pieces.some(piece => piece.index)) return mergeGeometries(pieces);

  // Preserve the original triangle order and shared vertices within each piece.
  const vertexCount = pieces.reduce((count, piece) => count + piece.attributes.position.count, 0);
  const indexCount = pieces.reduce((count, piece) => count + (piece.index?.count ?? piece.attributes.position.count), 0);
  const indices = vertexCount > 65535 ? new Uint32Array(indexCount) : new Uint16Array(indexCount);
  let vertexOffset = 0;
  let indexOffset = 0;
  for (const piece of pieces) {
    const count = piece.attributes.position.count;
    const index = piece.index?.array;
    if (index) {
      for (let i = 0; i < index.length; i++) indices[indexOffset++] = vertexOffset + index[i];
      piece.setIndex(null);
    } else {
      for (let i = 0; i < count; i++) indices[indexOffset++] = vertexOffset + i;
    }
    vertexOffset += count;
  }
  const geometry = mergeGeometries(pieces);
  geometry.setIndex(new THREE.BufferAttribute(indices, 1));
  return geometry;
}

function lathe(parent, color, profile, x, y, z, sides = 10, shadow = true) {
  const points = profile[0]?.isVector2 ? profile : profile.map(([radius, height]) => new THREE.Vector2(radius, height));
  return addMesh(parent, new THREE.LatheGeometry(points, sides), color, x, y, z, shadow);
}

function roundedShape(width, height, radius) {
  const x = width / 2;
  const y = height / 2;
  const shape = new THREE.Shape();
  shape.moveTo(-x + radius, -y);
  shape.lineTo(x - radius, -y);
  shape.quadraticCurveTo(x, -y, x, -y + radius);
  shape.lineTo(x, y - radius);
  shape.quadraticCurveTo(x, y, x - radius, y);
  shape.lineTo(-x + radius, y);
  shape.quadraticCurveTo(-x, y, -x, y - radius);
  shape.lineTo(-x, -y + radius);
  shape.quadraticCurveTo(-x, -y, -x + radius, -y);
  return shape;
}

function roundedBlock(parent, color, x, y, z, width, height, depth, radius) {
  const bevel = Math.min(.027, height * .24, radius * .48);
  const shape = roundedShape(width - 2 * bevel, depth - 2 * bevel, radius - bevel);
  const geometry = new THREE.ExtrudeGeometry(shape, {
    depth: height - 2 * bevel, bevelSize: bevel, bevelThickness: bevel, bevelSegments: 2, curveSegments: 4
  });
  geometry.rotateX(-Math.PI / 2).translate(0, bevel - height / 2, 0);
  return addMesh(parent, geometry, color, x, y, z);
}

function horizontalPlane(parent, material, x, y, z, width, depth) {
  const mesh = plane(parent, material, x, y, z, width, depth);
  mesh.rotation.x = -Math.PI / 2;
  mesh.receiveShadow = !material.transparent;
  return mesh;
}

export { addMesh, batch, box, canvasTexture, cylinder, groupAt, horizontalPlane, lathe, mapped, plane, randomFrom, rod, roundedBlock, roundedShape };

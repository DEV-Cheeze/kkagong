import * as THREE from './vendor/three.module.min.js';
import { mergeGeometries } from './vendor/BufferGeometryUtils.js';
import { cafeTableCenters, ceilingLamps, ceilingRise, counterRailZ, railsX, rearLampMount, room } from './cafe-lighting.js';
import { bakeCafeFloorShadow } from './cafe-floor-shadow.js';
import { cafeRearInterior, cafeRoomInterior, shadeCafeBeam, shadeCafeCeilings, shadeCafeWall, shadeRoomTrim } from './cafe-room-shadows.js';
import { bakeCounterShadows, counterTop, prepTop } from './counter-lighting.js';
import { counterReflectionLayer } from './counter-mirror.js';
import { shadeCeramicCup } from './ceramic-shadows.js';

export { room };
export const defaultSeatId = 'window-a';
export const cupSides = 48;
const displayCupSides = 16;

const windowMullions = [-4.40, -1.04, 2.52, 4.40];
export const cafeWindowFrame = { outer: '#a28970', frame: '#d6c2a8', face: '#f3e5cc' };
const doorBay = { left: windowMullions.at(-2), right: windowMullions.at(-1) };
const door = {
  left: doorBay.left + .077, right: doorBay.right - .077,
  bottom: .116, top: 2.642, stile: .071, head: .072, kick: .112
};
export const storefrontOpenings = windowMullions.slice(1).flatMap((edge, i) => {
  const left = windowMullions[i] + .056;
  const right = edge - .056;
  const transom = { left, right, bottom: 2.808, top: 3.073, z: .043 };
  const pane = edge === doorBay.right
    ? { left: door.left + door.stile, right: door.right - door.stile, bottom: door.bottom + door.kick, top: door.top - door.head, z: -.079 }
    : { left, right, bottom: .185, top: 2.691, z: .043 };
  return [pane, transom];
});

const { halfWidth: wallX, frontZ, backZ, height: wallH, rear } = room;
const roomDepth = frontZ - backZ;
const roomCenterZ = (frontZ + backZ) / 2;
const soffitY = 3.455;
const soffitTrim = .040;
const unitBox = new THREE.BoxGeometry();
const yAxis = new THREE.Vector3(0, 1, 0);
const materials = new Map();
const ceramicMaterials = new Map();
const cylinderGeometries = new Map();

function randomFrom(seed) {
  return () => {
    seed ^= seed << 13;
    seed ^= seed >>> 17;
    seed ^= seed << 5;
    return (seed >>> 0) / 4294967296;
  };
}

function canvasTexture(width, height, draw) {
  const canvas = Object.assign(document.createElement('canvas'), { width, height });
  const ctx = canvas.getContext('2d');
  ctx.imageSmoothingEnabled = false;
  draw(ctx);
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  texture.magFilter = THREE.NearestFilter;
  texture.minFilter = THREE.NearestFilter;
  texture.generateMipmaps = false;
  return texture;
}

export function cafeWindowGlass() {
  const windowTexture = canvasTexture(52, 70, ctx => {
    ctx.fillStyle = '#afc3ba';
    ctx.fillRect(0, 0, 52, 70);
    ctx.fillStyle = '#bbcec6';
    ctx.fillRect(0, 0, 52, 29);
    ctx.fillStyle = '#cfe0d6';
    for (let i = 0; i < 53; i++) ctx.fillRect(i, Math.floor(34 - i * .61), 1, 4);
    ctx.fillStyle = '#baced0';
    for (let i = 0; i < 53; i++) ctx.fillRect(i, Math.floor(47 - i * .61), 1, 2);
  });
  return new THREE.MeshBasicMaterial({ map: windowTexture, side: THREE.DoubleSide });
}

function oakTexture(base, lines, seed) {
  const random = randomFrom(seed);
  return canvasTexture(40, 64, ctx => {
    ctx.fillStyle = base;
    ctx.fillRect(0, 0, 40, 64);
    for (let i = 0; i < 95; i++) {
      ctx.fillStyle = lines[Math.floor(random() * lines.length)];
      ctx.fillRect(Math.floor(random() * 40), Math.floor(random() * 64), 1, 2 + Math.floor(random() * 17));
    }
  });
}

function counterOak(base, seed) {
  const random = randomFrom(seed);
  return canvasTexture(48, 64, ctx => {
    ctx.fillStyle = base;
    ctx.fillRect(0, 0, 48, 64);
    const wash = ctx.createLinearGradient(0, 0, 48, 0);
    wash.addColorStop(0, '#70523a16');
    wash.addColorStop(.25 + random() * .38, '#f0d3b52b');
    wash.addColorStop(1, '#70523a12');
    ctx.fillStyle = wash;
    ctx.fillRect(0, 0, 48, 64);
    for (let i = 0; i < 8; i++) {
      ctx.fillStyle = i % 3 ? '#855e3d10' : '#f0d4b717';
      ctx.fillRect(Math.floor(random() * 48), Math.floor(random() * 40), 1, 18 + Math.floor(random() * 24));
    }
  });
}

function leafTexture(palette) {
  return canvasTexture(20, 12, ctx => {
    const profile = [[0,1],[0,2],[1,3],[2,4],[2,4],[3,5],[3,5],[3,5],[4,5],[4,5],[4,4],[4,4],[4,3],[4,3],[4,2],[5,2],[5,1],[5,1],[6,0],[6,0]];
    for (let x = 0; x < profile.length; x++) {
      const [top, height] = profile[x];
      ctx.fillStyle = palette[0];
      ctx.fillRect(x, top, 1, height + 2);
      if (height) {
        ctx.fillStyle = palette[(x * 7 % 13) < 4 ? 2 : 1];
        ctx.fillRect(x, top + 1, 1, height);
      }
      if (height > 2 && x % 3 !== 0) {
        ctx.fillStyle = palette[2];
        ctx.fillRect(x, top + 2, 1, 1);
      }
    }
    ctx.fillStyle = palette[0];
    ctx.fillRect(2, 6, 11, 1);
    ctx.fillStyle = palette[2];
    ctx.fillRect(5, 5, 5, 1);
    ctx.fillRect(9, 6, 7, 1);
  });
}

function material(color) {
  if (typeof color !== 'string') return color;
  if (!materials.has(color)) materials.set(color, new THREE.MeshLambertMaterial({ color, flatShading: true }));
  return materials.get(color);
}

export function ceramicMaterial(color) {
  if (!ceramicMaterials.has(color)) ceramicMaterials.set(color, new THREE.MeshLambertMaterial({ color, flatShading: false }));
  return ceramicMaterials.get(color);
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
    const geometry = child.geometry.index ? child.geometry.toNonIndexed() : child.geometry.clone();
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
    const geometry = mergeGeometries(data.geometries);
    for (const piece of data.geometries) piece.dispose();
    const mesh = new THREE.Mesh(geometry, material);
    mesh.castShadow = data.castShadow;
    mesh.receiveShadow = data.receiveShadow;
    mesh.renderOrder = data.renderOrder;
    mesh.layers.mask = data.layers;
    group.add(mesh);
  }
}

const ink = {
  base: '#8b6b54', lowerBase: '#b08c70', trim: '#b5a086',
  cream: '#fff2d7', white: '#fff6e3', tableRim: '#a38c73', tableEdge: '#dfcdb1',
  welt: '#9d866e', metal: '#6d5c4d', metalLight: '#b8a58c', dark: '#40362f',
  lightWood: '#d7a074', wood: '#b98056', woodDark: '#80563e', woodLight: '#edbc89',
  seat: '#e7d3b1', seatTan: '#ce9a70',
  glassFrame: '#7f7968', glassLight: '#d5ccb5'
};

function buildEntryDoor(front, outer, frame, face) {
  const middle = (door.left + door.right) / 2;
  const width = door.right - door.left;
  const height = door.top - door.bottom;
  const centerY = door.bottom + height / 2;
  box(front, outer, middle, door.top + .027, -.103, width + .132, .042, .076, false);
  box(front, frame, middle, door.top + .030, -.149, width + .116, .031, .024, false);
  for (const x of [door.left + door.stile / 2, door.right - door.stile / 2]) {
    box(front, outer, x, centerY, -.116, door.stile, height, .074, false);
    box(front, frame, x, centerY, -.157, door.stile - .023, height - .028, .022, false);
    box(front, face, x - .012, centerY, -.170, .015, height - .033, .010, false);
  }
  for (const [y, rail] of [[door.bottom + door.kick / 2, door.kick], [door.top - door.head / 2, door.head]]) {
    box(front, outer, middle, y, -.116, width, rail, .077, false);
    box(front, frame, middle, y + .006, -.157, width - .027, rail - .025, .023, false);
    box(front, face, middle, y + rail / 2 - .021, -.169, width - .042, .013, .011, false);
  }
  const latch = door.left + .128;
  for (const y of [.98, 1.24]) box(front, '#766858', latch, y, -.168, .051, .035, .084, false);
  rod(front, '#766858', [latch, .966, -.212], [latch, 1.254, -.212], .022, 6, false);
  rod(front, '#c9b99f', [latch - .011, .986, -.229], [latch - .011, 1.239, -.229], .009, 5, false);
  for (const y of [.40, 2.33]) box(front, '#857766', door.right - .016, y, -.155, .044, .077, .027, false);
}

function buildEnvelope(scene) {
  const ground = groupAt(scene);
  box(ground, ink.base, 0, -.27, roomCenterZ, 9.8, .26, roomDepth + .43, false);
  box(ground, ink.lowerBase, 0, -.13, roomCenterZ, 9.91, .12, roomDepth + .54, false);
  box(ground, '#ead9bf', 0, -.055, roomCenterZ, 9.82, .11, roomDepth + .44, false);
  const floor = plane(ground, '#f0e3cf', 0, .005, roomCenterZ, 9.76, roomDepth + .37);
  floor.rotation.x = -Math.PI / 2;
  floor.receiveShadow = true;
  box(ground, '#cfb99f', 0, -.01, frontZ + .049, 8.9, .083, .25, false);

  const plaster = '#f7eedf';
  const warmPlaster = '#f3e7d5';
  const wallCap = '#d0b597';
  const walls = {};
  const storefrontPlaster = [];
  const sideSoffit = soffitY + ceilingRise - soffitTrim / 2;
  for (const spec of [
    { id: 'back', x: 0, z: backZ, yaw: 0, length: 9.68, material: warmPlaster },
    { id: 'left', x: -wallX, z: roomCenterZ, yaw: Math.PI / 2, length: roomDepth + .16, material: plaster },
    { id: 'right', x: wallX, z: roomCenterZ, yaw: -Math.PI / 2, length: roomDepth + .16, material: plaster }
  ]) {
    const full = groupAt(scene, spec.x, 0, spec.z, spec.yaw);
    const cut = groupAt(scene, spec.x, 0, spec.z, spec.yaw);
    const side = spec.length / 2;
    const segments = spec.id === 'back' ? [[-side, rear.left], [rear.right, side]] : [[-side, side]];
    for (const [left, right] of segments) {
      const center = (left + right) / 2;
      const width = right - left;
      const wall = box(full, spec.material, center, wallH / 2, 0, width, wallH, .16, false);
      const lateral = spec.id !== 'back';
      const join = lateral ? sideSoffit : cafeRoomInterior.ceiling;
      shadeCafeWall(wall, 'front', cafeRoomInterior, lateral, join);
      wall.receiveShadow = true;
      box(full, ink.trim, center, .061, .095, width, .11, .043, false);
      box(full, '#e6d6bf', center, .128, .09, width, .036, .038, false);
      box(cut, spec.material, center, .096, 0, width, .19, .16, false);
      box(cut, wallCap, center, .203, 0, width, .039, .20, false);
      box(cut, ink.trim, center, .06, .087, width, .10, .038, false);
    }
    if (spec.id === 'back') buildRearSpace(full, cut, ground, spec.material);
    box(full, wallCap, 0, wallH + .025, 0, spec.length + .025, .07, .23, false);
    walls[spec.id] = { full, cut };
  }
  for (const sign of [-1, 1]) {
    const end = (frontZ - .20 - roomCenterZ) * sign;
    const reveal = box(walls[sign < 0 ? 'left' : 'right'].full, '#e2d0b7', end,
      1.84 + ceilingRise / 2, .015, .30, 3.66 + ceilingRise, .26, false);
    storefrontPlaster.push({ mesh: reveal, sides: ['front', sign < 0 ? 'right' : 'left'], wall: { lateral: true, top: sideSoffit } });
  }

  const front = groupAt(scene, 0, 0, frontZ);
  const storefrontFrame = groupAt(front);
  const frontCut = groupAt(scene, 0, 0, frontZ);
  walls.front = { full: front, cut: frontCut };
  const { outer, frame, face } = cafeWindowFrame;

  for (const x of [-4.54, 4.54]) {
    const post = box(front, plaster, x, wallH / 2, 0, .34, wallH, .29, false);
    storefrontPlaster.push({ mesh: post, sides: ['back', x < 0 ? 'right' : 'left'], wall: { top: cafeRoomInterior.ceiling } });
    post.receiveShadow = true;
    box(frontCut, ink.trim, x, .19, 0, .30, .38, .26, false);
  }
  const header = box(front, plaster, 0, 3.41 + ceilingRise / 2, 0, 9.18, .58 + ceilingRise, .23, false);
  storefrontPlaster.push({ mesh: header, sides: ['back', 'bottom'], wall: { top: cafeRoomInterior.ceiling } });
  box(front, wallCap, 0, wallH + .025, 0, 9.54, .07, .23, false);
  box(frontCut, '#c6af92', 0, .055, 0, 9.34, .11, .23, false);

  const neutralGlazing = groupAt(scene, 0, 0, frontZ);
  const neutralPane = cafeWindowGlass();
  for (const { left, right, bottom, top, z } of storefrontOpenings) {
    const x = (left + right) / 2;
    const y = (bottom + top) / 2;
    plane(neutralGlazing, neutralPane, x, y, z, right - left, top - bottom);
  }
  for (let i = 1; i < windowMullions.length; i++) {
    const left = windowMullions[i - 1];
    const right = windowMullions[i];
    const width = right - left;
    const center = (left + right) / 2;
    if (right === doorBay.right) box(frontCut, frame, center, .145, -.022, width, .067, .172, false);
    else box(frontCut, '#b8c8bd', center, .195, 0, width, .216, .043, false);
  }
  batch(neutralGlazing);

  for (const x of windowMullions) {
    box(storefrontFrame, outer, x, 1.55, -.014, .126, 3.10, .144, false);
    box(storefrontFrame, frame, x, 1.55, -.087, .081, 3.10, .046, false);
    box(storefrontFrame, face, x - .023, 1.55, -.113, .024, 3.10, .016, false);
    box(frontCut, frame, x, .144, 0, .133, .231, .12, false);
  }
  const sillWidth = doorBay.left + 4.46;
  const sillX = doorBay.left - sillWidth / 2;
  for (const [x, y, width] of [[sillX, .125, sillWidth], [0, 2.75, 8.92], [0, 3.13, 8.92]]) {
    box(storefrontFrame, outer, x, y, -.028, width, .128, .159, false);
    box(storefrontFrame, frame, x, y + .016, -.109, width - .010, .082, .033, false);
    box(storefrontFrame, face, x, y + .047, -.122, width - .010, .026, .018, false);
  }
  const thresholdX = (doorBay.left + doorBay.right) / 2;
  const thresholdWidth = doorBay.right - doorBay.left;
  box(storefrontFrame, outer, thresholdX, .051, -.031, thresholdWidth, .099, .210, false);
  box(storefrontFrame, '#ded0b7', thresholdX, .103, -.044, thresholdWidth - .041, .030, .174, false);
  box(storefrontFrame, outer, 0, 3.358, -.128, 8.98, .052, .069, false);
  box(storefrontFrame, frame, 0, 3.368, -.169, 8.96, .026, .019, false);
  for (const x of [-4.44, -3.07, -1.04, .96, 2.52, 4.44]) {
    box(storefrontFrame, frame, x, 3.251, -.139, .057, .178, .047, false);
  }
  buildEntryDoor(storefrontFrame, outer, frame, face);
  shadeRoomTrim([storefrontFrame], storefrontPlaster);
  shadeRoomTrim([frontCut]);

  const glassGlint = new THREE.MeshBasicMaterial({ color: '#fffdfa', transparent: true, opacity: .080, depthWrite: false });
  for (const [x, y, length] of [[-3.35, 1.69, .82], [-2.84, 1.77, 1.36], [.17, 1.5, 1.8], [.6, 1.61, .9], [3.38, 1.52, .7]]) {
    const shine = plane(front, glassGlint, x, y, -.045, .031, length * .73);
    shine.rotation.z = -.57;
    shine.renderOrder = 13;
  }

  batch(ground);
  return { walls, neutralGlazing };
}

function buildRearSpace(wall, cut, ground, plaster) {
  const width = rear.right - rear.left;
  const center = (rear.left + rear.right) / 2;
  const halfDepth = rear.depth / 2;
  const floor = groupAt(ground, center, 0, backZ - halfDepth);
  box(floor, ink.base, 0, -.270, 0, width + .20, .26, rear.depth + .16, false);
  box(floor, ink.lowerBase, 0, -.130, 0, width + .22, .12, rear.depth + .17, false);
  box(floor, '#d7c4a7', 0, -.051, 0, width + .17, .12, rear.depth + .14, false).receiveShadow = true;
  const lintel = box(wall, plaster, center, rear.height + (wallH - rear.height) / 2, 0, width, wallH - rear.height, .16, false);
  shadeCafeWall(lintel, 'front', cafeRoomInterior);
  box(wall, '#c4b095', center, rear.height - .025, -.020, width, .050, .235, false);
  const backWall = box(wall, '#c2ad93', center, rear.height / 2, -rear.depth, width + .17, rear.height, .14, false);
  shadeCafeWall(backWall, 'front', cafeRearInterior);
  backWall.receiveShadow = true;
  box(wall, '#ab9477', center, .092, -rear.depth + .082, width, .14, .045, false);
  box(cut, '#b29d82', center, .095, -rear.depth, width + .17, .19, .15, false);
  for (const x of [rear.left, rear.right]) {
    const side = box(wall, '#cbbc9f', x, rear.height / 2, -halfDepth, .14, rear.height, rear.depth, false);
    shadeCafeWall(side, x === rear.left ? 'right' : 'left', cafeRearInterior, true);
    side.receiveShadow = true;
    box(wall, '#b19b81', x, rear.height + .015, -halfDepth, .17, .05, rear.depth, false);
    box(cut, '#b29d82', x, .095, -halfDepth, .15, .19, rear.depth, false);
  }
  const vent = groupAt(wall, rear.right - .38, 2.43, -rear.depth + .107);
  cylinder(vent, '#777b70', 0, 0, 0, .163, .071, 12, .163, false).rotation.x = Math.PI / 2;
  cylinder(vent, '#4c5651', 0, 0, .041, .136, .018, 12, .136, false).rotation.x = Math.PI / 2;
  for (let i = -2; i <= 2; i++) box(vent, '#94998a', 0, i * .041, .052, .25 - Math.abs(i) * .035, .010, .009, false);
}

function roundedPipe(points, width, bendRadius = .23) {
  const path = new THREE.CurvePath();
  const joints = points.map(point => new THREE.Vector3(...point));
  let previous = joints[0];
  for (let i = 1; i < joints.length - 1; i++) {
    const joint = joints[i];
    const incoming = joints[i - 1].clone().sub(joint);
    const outgoing = joints[i + 1].clone().sub(joint);
    const trim = Math.min(bendRadius, incoming.length() * .43, outgoing.length() * .43);
    const enter = joint.clone().add(incoming.setLength(trim));
    const exit = joint.clone().add(outgoing.setLength(trim));
    path.add(new THREE.LineCurve3(previous, enter));
    path.add(new THREE.QuadraticBezierCurve3(enter, joint, exit));
    previous = exit;
  }
  path.add(new THREE.LineCurve3(previous, joints.at(-1)));
  return new THREE.TubeGeometry(path, Math.max(12, Math.ceil(path.getLength() / .082)), width, 8, false);
}

function buildCeiling(scene) {
  const ceiling = groupAt(scene);
  const full = groupAt(ceiling, 0, ceilingRise, 0);
  const roof = groupAt(scene);
  const roofMarks = groupAt(roof, 0, ceilingRise, 0);
  // Composite the translucent roof over the room without extending its silhouette.
  const roofOverlay = {
    transparent: true, depthWrite: false, premultipliedAlpha: true,
    blending: THREE.CustomBlending,
    blendSrc: THREE.DstAlphaFactor, blendDst: THREE.OneMinusSrcAlphaFactor,
    blendSrcAlpha: THREE.ZeroFactor, blendDstAlpha: THREE.OneFactor,
    userData: { sourceAtop: true }
  };
  const roofSurface = new THREE.MeshBasicMaterial({
    ...roofOverlay, color: '#f8e6c3', side: THREE.DoubleSide
  });
  const roofEdges = new THREE.MeshBasicMaterial({ ...roofOverlay, color: '#c8a982' });
  const roofFixtures = new THREE.MeshBasicMaterial({ ...roofOverlay, color: '#b89b76' });
  const roofPlane = plane(roof, roofSurface, 0, wallH + .125, roomCenterZ, 9.53, roomDepth + .25);
  roofPlane.rotation.x = -Math.PI / 2;
  roofPlane.renderOrder = 5;
  for (const x of [-4.67, 4.67]) box(roof, roofEdges, x, wallH + .09, roomCenterZ, .085, .057, roomDepth + .32, false).renderOrder = 6;
  for (const z of [backZ - .12, frontZ + .12]) box(roof, roofEdges, 0, wallH + .09, z, 9.42, .057, .085, false).renderOrder = 6;

  const mainCeiling = box(ceiling, '#e9d1b0', 0, wallH + .055, roomCenterZ, 9.64, .14, roomDepth + .26, false);
  const rearCenter = (rear.left + rear.right) / 2;
  const rearCenterZ = backZ - rear.depth / 2;
  const rearWidth = rear.right - rear.left;
  const rearCeiling = box(ceiling, '#c8b698', rearCenter, rear.height + .039, rearCenterZ, rearWidth + .13, .117, rear.depth, false);
  const rearRoof = plane(roof, roofSurface, rearCenter, rear.height + .120, rearCenterZ, rearWidth + .12, rear.depth);
  rearRoof.rotation.x = -Math.PI / 2;
  rearRoof.renderOrder = 5;
  box(roof, roofEdges, rearCenter, rear.height + .09, backZ - rear.depth, rearWidth + .13, .045, .066, false).renderOrder = 6;
  for (const x of [-4.38, 4.38]) {
    const beam = box(full, '#dac4a6', x, 3.575, roomCenterZ, .53, .27, roomDepth + .09, false);
    const trim = box(full, '#f6e8cf', x, soffitY, roomCenterZ, .55, soffitTrim, roomDepth + .09, false);
    shadeCafeBeam(beam, trim);
  }
  const centerBeam = box(full, '#e9d7b9', .05, 3.597, 3.62, .37, .20, 5.82, false);
  const centerTrim = box(full, '#fbefd9', .05, 3.492, 3.62, .38, .036, 5.83, false);
  shadeCafeBeam(centerBeam, centerTrim);
  for (const [z, length, height] of [[backZ + .69, .52, .27], [-2.62, .51, .29], [2.84, .51, .22], [6.13, .39, .21]]) {
    const beam = box(full, '#dabf9b', 0, 3.704 - height / 2, z, 9.32, height, length, false);
    const trim = box(full, '#fff0d6', 0, 3.696 - height, z, 9.33, .036, length + .011, false);
    shadeCafeBeam(beam, trim);
    box(full, '#a9957d', 0, 3.717 - height, z - length / 2, 9.31, .020, .020, false);
    box(roofMarks, roofFixtures, 0, 3.63, z, 9.27, .030, .12, false).renderOrder = 6;
  }

  const track = '#756b61';
  const trackInset = '#ded0b8';
  const bulb = new THREE.MeshBasicMaterial({ color: '#fff9e4' });
  const diffuser = new THREE.MeshBasicMaterial({ color: '#ffd286' });
  const warmBulb = bulb.color.clone();
  const warmDiffuser = diffuser.color.clone();
  const whiteBulb = new THREE.Color('#ffffff');
  const whiteDiffuser = new THREE.Color('#f2f2ed');
  const unlit = new THREE.Color('#aa9c85');
  const down = new THREE.Vector3(0, -1, 0);
  for (const { mount, direction } of ceilingLamps) {
    const lamp = groupAt(ceiling, ...mount);
    box(lamp, '#776b5e', 0, .043, 0, .086, .062, .085, false);
    const head = groupAt(lamp, 0, -.013, 0);
    head.quaternion.setFromUnitVectors(down, new THREE.Vector3(...direction));
    cylinder(head, '#897c68', 0, -.015, 0, .074, .150, 9, .080, false);
    cylinder(head, '#f3e9d3', 0, -.036, 0, .073, .124, 9, .084, false);
    cylinder(head, '#948267', 0, -.103, 0, .085, .018, 9, .085, false);
    cylinder(head, diffuser, 0, -.115, 0, .076, .015, 9, .078, false);
    cylinder(head, bulb, 0, -.126, 0, .066, .012, 9, .071, false);
  }
  const railFront = 5.865;
  const railBack = counterRailZ + .09;
  const railCenter = (railFront + railBack) / 2;
  const railLength = railFront - railBack;
  for (const x of railsX) {
    box(full, track, x, 3.391, railCenter, .086, .048, railLength, false);
    box(full, trackInset, x - .015, 3.374, railCenter, .056, .020, railLength, false);
    for (const z of [railBack + .14, -5.59, -2.04, 1.20, 4.67]) {
      box(full, track, x, 3.529, z, .025, .253, .024, false);
      box(full, '#bdb09a', x, 3.642, z, .064, .026, .056, false);
    }
    box(roofMarks, roofFixtures, x, 3.415, railCenter, .060, .021, railLength, false).renderOrder = 6;
  }
  box(full, track, .04, 3.299, counterRailZ, 7.54, .05, .078, false);
  box(full, trackInset, .04, 3.283, counterRailZ + .023, 7.51, .016, .034, false);
  for (const x of [-2.73, -.19, 2.87]) box(full, track, x, 3.439, counterRailZ, .024, .281, .025, false);
  const [rearLampX, rearLampY, rearLampZ] = rearLampMount;
  box(ceiling, track, rearLampX, rearLampY + .074, rearLampZ, .56, .047, .090, false);
  for (const side of [-1, 1]) box(ceiling, track, rearLampX + side * .195, rearLampY + .118, rearLampZ, .024, .092, .026, false);

  const ventX = -1.235;
  const ventZ = -1.475;
  box(full, '#6d6154', ventX, 3.606, ventZ, 1.51, .215, 1.43, false);
  box(full, '#dfd3bd', ventX, 3.514, ventZ, 1.47, .072, 1.39, false);
  box(full, '#f8eedc', ventX, 3.471, ventZ, 1.375, .033, 1.299, false);
  box(full, '#655e54', ventX, 3.451, ventZ, .99, .028, .895, false);
  box(full, '#aaa092', ventX, 3.435, ventZ, .913, .020, .828, false);
  for (let i = -6; i <= 6; i++) box(full, '#cfc1aa', ventX, 3.423, ventZ + i * .062, .917, .013, .021, false);
  for (let i = -7; i <= 7; i++) box(full, '#746d60', ventX + i * .056, 3.415, ventZ, .018, .017, .816, false);
  for (const sign of [-1, 1]) {
    box(full, '#786d5e', ventX + sign * .591, 3.447, ventZ, .079, .026, 1.105, false);
    box(full, '#665b4d', ventX, 3.447, ventZ + sign * .573, 1.104, .024, .068, false);
    box(full, '#cbbc9e', ventX + sign * .571, 3.435, ventZ, .019, .017, 1.073, false);
  }
  box(roofMarks, roofFixtures, ventX, 3.50, ventZ, 1.36, .035, 1.37, false).renderOrder = 6;

  const pipes = [
    { width: .072, color: '#f2e4cd', points: [[-.52, 3.656, -1.51], [-.41, 3.656, -1.51], [-.41, 3.485, -1.51], [3.65, 3.485, -1.51], [3.92, 3.485, -1.24], [4.10, 3.410, -1.24]] },
    { width: .043, color: '#d0c0a7', points: [[-.53, 3.602, -1.72], [-.58, 3.516, -1.72], [3.60, 3.516, -1.72], [3.97, 3.516, -1.35]] },
    { width: .065, color: '#f8eed9', points: [[4.13, 3.399, 6.12], [4.13, 3.399, backZ + 1.19], [4.13, 3.240, backZ + .90], [4.08, 3.240, backZ + .27], [3.84, 3.240, backZ], [3.84, 2.47 - ceilingRise, backZ]] },
    { width: .053, color: '#e8dac0', points: [[3.936, 3.400, 6.12], [3.936, 3.400, backZ + 1.38], [3.936, 3.225, backZ + 1.07], [3.88, 3.225, backZ + .37], [3.64, 3.225, backZ + .13], [3.64, 2.51 - ceilingRise, backZ + .13]] },
    { width: .077, color: '#f8ecd4', points: [[-4.04, 3.420, backZ + .89], [-4.04, 3.420, 3.01], [-3.57, 3.420, 3.50], [-1.27, 3.420, 3.50]] }
  ];
  for (const { width, color, points } of pipes) {
    const tube = roundedPipe(points, width);
    addMesh(full, tube, color, 0, 0, 0, false);
    addMesh(roofMarks, tube, roofFixtures, 0, 0, 0, false).renderOrder = 6;
  }
  for (const [x, y, width] of [[4.13, 3.399, .065], [3.936, 3.400, .053], [-4.04, 3.420, .077]]) {
    for (const z of [-4.69, -2.96, -.21, 1.55, 2.51]) {
      rod(full, '#a49680', [x, y, z - .034], [x, y, z + .034], width + .020, 8, false);
      box(full, '#988773', x, (3.655 + y) / 2, z, .035, 3.655 - y, .036, false);
    }
  }
  for (const x of [.46, 1.86, 3.12]) {
    rod(full, '#aa9c86', [x - .03, 3.485, -1.51], [x + .03, 3.485, -1.51], .090, 8, false);
    box(full, '#a2927a', x, 3.581, -1.51, .023, .194, .035, false);
  }

  shadeCafeCeilings(ceiling, mainCeiling, rearCeiling);
  batch(ceiling);
  batch(roof);
  return {
    setLampAppearance({ tone, strength }) {
      const light = Math.min(1, Math.sqrt(strength));
      bulb.color.copy(warmBulb).lerp(whiteBulb, tone).lerp(unlit, 1 - light);
      diffuser.color.copy(warmDiffuser).lerp(whiteDiffuser, tone).lerp(unlit, 1 - light);
    },
    show(firstPerson, zoom) {
      ceiling.visible = firstPerson;
      const fade = 1 - THREE.MathUtils.smoothstep(zoom, 1.02, 1.98);
      roof.visible = !firstPerson && fade > .005;
      roofSurface.opacity = .105 * fade;
      roofEdges.opacity = .31 * fade;
      roofFixtures.opacity = .16 * fade;
    }
  };
}

function buildPlant(parent, leafMaterials, seed, x, z, size, potColor, heightOffset = 0) {
  const g = groupAt(parent, x, heightOffset, z);
  g.scale.setScalar(size);
  const random = randomFrom(seed);
  cylinder(g, '#6a5848', 0, .036, 0, .25, .071, 10, .23);
  cylinder(g, potColor, 0, .201, 0, .272, .292, 10, .187);
  cylinder(g, potColor, 0, .341, 0, .292, .073, 10, .281);
  cylinder(g, '#4d3e2d', 0, .381, 0, .263, .017, 10);
  rod(g, '#546149', [0, .35, 0], [.11, 1.54, .02], .035);

  for (let i = 0; i < 10; i++) {
    const azimuth = i * 2.399 + random() * .52;
    const baseY = .51 + i * .103;
    const reach = .33 + random() * .33 - i * .017;
    const xTip = Math.cos(azimuth) * reach + .06;
    const zTip = Math.sin(azimuth) * reach;
    const yTip = baseY + .22 + random() * .15;
    rod(g, '#657452', [.04, baseY, 0], [xTip, yTip, zTip], .019);
    for (let j = 0; j < 3; j++) {
      const s = .46 + j * .255;
      const len = .30 + random() * .20;
      const leafYaw = -azimuth + (j % 2 ? -.71 : .72);
      const bud = groupAt(g, xTip * s, baseY + (yTip - baseY) * s, zTip * s, leafYaw);
      bud.rotation.z = -.08 - random() * .28;
      const leaf = plane(bud, leafMaterials[(i + j) % leafMaterials.length], len * .38, 0, 0, len, len * (.60 + random() * .22), true);
      leaf.rotation.x = -Math.PI / 2 + (random() - .46) * .88;
    }
  }
}

function cup(parent, x, y, z, { color = '#fff0d4', scale = 1, handle = true, sides = cupSides } = {}) {
  const g = groupAt(parent, x, y, z);
  g.scale.setScalar(scale);
  const saucer = lathe(g, ceramicMaterial('#ddc9ab'), [
    [0, .001], [.090, .001], [.101, .007], [.116, .021], [.118, .027],
    [.115, .031], [.099, .032], [.069, .026], [0, .026]
  ], 0, 0, 0, sides);
  const bowl = lathe(g, ceramicMaterial(color), [
    [0, .026], [.056, .026], [.061, .030], [.068, .053], [.075, .083],
    [.080, .111], [.082, .131], [.081, .138], [.078, .142], [.074, .142],
    [.071, .138], [.070, .131], [.066, .103], [.060, .071], [.053, .047], [0, .047]
  ], 0, 0, 0, sides);
  cylinder(g, '#795138', 0, .126, 0, .069, .006, sides);
  const grip = handle ? cupHandle(g, color, [
    [.078, .110], [.095, .107], [.111, .107], [.111, .083],
    [.111, .060], [.084, .055], [.067, .059]
  ], .009, sides) : null;
  shadeCeramicCup(bowl, saucer, grip, { foot: .056, base: .026, lip: .142, plate: .118 });
}

function cupHandle(parent, color, outline, thickness, sides = cupSides) {
  const [top, start, high, outside, low, end, bottom] = outline.map(([x, y]) => new THREE.Vector3(x, y, 0));
  // Each end ring sits inside the ceramic wall. The middle of the handle stays outside the cup.
  const curve = new THREE.CurvePath();
  curve.add(new THREE.CubicBezierCurve3(top, start, high, outside));
  curve.add(new THREE.CubicBezierCurve3(outside, low, end, bottom));
  const radialSegments = Math.max(6, sides / 4);
  return addMesh(parent, new THREE.TubeGeometry(curve, sides / 2, thickness, radialSegments), ceramicMaterial(color), 0, 0, 0);
}

function pastry(parent, x, y, z, kind, rotate) {
  const g = groupAt(parent, x, y, z, rotate);
  if (kind === 0) {
    for (let i = -2; i <= 2; i++) {
      const radius = .057 - Math.abs(i) * .008;
      const part = cylinder(g, Math.abs(i) === 1 ? '#b77a4d' : '#c08954', i * .048, .056, Math.abs(i) * -.021, radius, .060, 7);
      part.rotation.z = Math.PI / 2;
      box(g, '#e5ad68', i * .045, .092 - Math.abs(i) * .012, -.005 - Math.abs(i) * .018, .035, .012, .048);
    }
  } else if (kind === 1) {
    box(g, '#a37053', 0, .044, 0, .184, .088, .136);
    box(g, '#ead39d', 0, .079, 0, .185, .024, .137);
    box(g, '#6e4536', 0, .107, 0, .184, .034, .136);
    box(g, '#c88467', -.025, .127, .025, .042, .018, .040);
  } else {
    cylinder(g, '#b58a60', 0, .042, 0, .084, .072, 8, .058);
    cylinder(g, '#e8b678', 0, .083, 0, .093, .035, 9, .083);
    for (const dx of [-.038, .03]) box(g, '#885c47', dx, .105, dx * .47, .025, .012, .026);
  }
}

const glassware = new THREE.MeshBasicMaterial({
  color: '#d0e0d5', transparent: true, opacity: .22, side: THREE.DoubleSide, depthWrite: false
});
const glassShine = new THREE.MeshBasicMaterial({
  color: '#fff6e2', transparent: true, opacity: .59, depthWrite: false
});

function lathe(parent, color, profile, x, y, z, sides = 10, shadow = true) {
  const points = profile[0]?.isVector2 ? profile : profile.map(([radius, height]) => new THREE.Vector2(radius, height));
  return addMesh(parent, new THREE.LatheGeometry(points, sides), color, x, y, z, shadow);
}

function glassCup(parent, x, y, z, radius, height) {
  const glass = groupAt(parent, x, y, z);
  const base = radius * .78;
  cylinder(glass, '#a6b1a8', 0, .014, 0, base, .027, 10, base * .97, false);
  lathe(glass, glassware, [[base, .025], [radius, height - .010]], 0, 0, 0, 10, false).renderOrder = 2;
  lathe(glass, '#c1cbc0', [
    [radius - .009, height - .014], [radius + .002, height - .014],
    [radius + .003, height], [radius - .009, height]
  ], 0, 0, 0, 10, false);
  box(glass, glassShine, -base * .58, height * .48, radius * .83, .017, height * .62, .009, false).renderOrder = 3;
  box(glass, '#e5e8d8', radius * .62, height - .014, radius * .62, .028, .014, .024, false);
}

function dripper(parent, x, y, z, color, shade, scale = 1) {
  const brewer = groupAt(parent, x, y, z);
  brewer.scale.setScalar(scale);
  cylinder(brewer, '#514634', 0, .021, 0, .128, .027, 12, .11);
  cylinder(brewer, color, 0, .043, 0, .109, .026, 12);
  lathe(brewer, color, [
    [0, .052], [.064, .052], [.137, .181], [.124, .192],
    [.109, .175], [.053, .071], [0, .071]
  ], 0, 0, 0, 12);
  lathe(brewer, shade, [[.125, .179], [.141, .179], [.139, .197], [.121, .197]], 0, 0, 0, 12);
  rod(brewer, shade, [.112, .104, 0], [.155, .153, .007], .015, 5);
  rod(brewer, shade, [.155, .153, .007], [.130, .176, .006], .015, 5);
}

function paperCups(parent, x, y, z, radius, count, color) {
  const stack = groupAt(parent, x, y, z);
  const height = .136 + (count - 1) * .022;
  lathe(stack, color, [
    [0, .009], [radius * .71, .009], [radius, height],
    [radius - .010, height], [radius * .61, .033], [0, .033]
  ], 0, 0, 0);
  for (let i = 0; i < count; i++) {
    const ringY = height - i * .022;
    const ringRadius = radius - i * .0016;
    lathe(stack, '#f4e5ca', [[ringRadius - .006, ringY - .010], [ringRadius + .004, ringY - .010], [ringRadius + .004, ringY + .003]], 0, 0, 0, 10, false);
  }
}

function counterShelf(parent) {
  const shelf = groupAt(parent, 0, 0, .22);
  const upper = 2.59;
  const lower = 1.971;
  for (const y of [lower, upper]) {
    box(shelf, '#755238', -.93, y - .05, .135, 3.89, .090, .468);
    box(shelf, '#c7905c', -.93, y - .019, .175, 3.96, .067, .51);
    box(shelf, '#eec087', -.93, y + .023, .173, 3.973, .032, .517);
    for (const x of [-2.43, .58]) {
      box(shelf, '#a17a55', x, y - .155, .022, .082, .225, .131);
      box(shelf, '#775c43', x, y - .081, .178, .070, .089, .215);
    }
  }

  const upperSurface = upper + .040;
  cup(shelf, -2.57, upperSurface, .226, { color: '#f1e6cf', scale: 1.17, sides: displayCupSides });
  glassCup(shelf, -2.24, upperSurface, .207, .116, .215);
  for (const [x, tint] of [[-1.91, '#423328'], [-1.49, '#40322b'], [-1.075, '#322d29']]) {
    glassCup(shelf, x, upperSurface, .175, .119, .166);
    dripper(shelf, x, upperSurface + .168, .175, tint, '#241f19', 1.04);
  }
  glassCup(shelf, -.51, upperSurface, .225, .106, .189);
  dripper(shelf, -.51, upperSurface + .186, .225, '#4c7470', '#315654', 1.02);
  for (const [x, z, size, h] of [[-.12, .21, .080, .139], [.11, .19, .094, .185], [.33, .235, .089, .149], [.55, .17, .083, .173], [.76, .233, .092, .158]]) {
    glassCup(shelf, x, upperSurface, z, size, h);
  }

  const lowerSurface = lower + .04;
  const speaker = groupAt(shelf, -2.438, lowerSurface, .196);
  box(speaker, '#634c37', 0, .139, 0, .725, .277, .296);
  box(speaker, '#b4a17a', 0, .147, .012, .708, .274, .292);
  box(speaker, '#d5c29b', 0, .142, .165, .658, .235, .030);
  const grille = canvasTexture(56, 19, ctx => {
    ctx.fillStyle = '#9e8865';
    ctx.fillRect(0, 0, 56, 19);
    for (let r = 0; r < 19; r++) {
      for (let c = r % 2; c < 56; c += 2) {
        ctx.fillStyle = (c + r * 3) % 7 < 2 ? '#6d5c47' : '#836e51';
        ctx.fillRect(c, r, 1, 1);
      }
    }
  });
  plane(speaker, mapped(grille), 0, .141, .182, .616, .189);
  box(speaker, '#e9d2a7', -.073, .145, .185, .116, .025, .014);
  box(speaker, '#f1cf8c', .256, .226, .181, .019, .014, .012);

  glassCup(shelf, -1.941, lowerSurface, .230, .092, .160);
  glassCup(shelf, -1.728, lowerSurface, .230, .081, .134);
  paperCups(shelf, -1.439, lowerSurface, .206, .100, 3, '#d5bb92');
  paperCups(shelf, -1.107, lowerSurface, .219, .101, 6, '#e3d3bb');
  paperCups(shelf, -.867, lowerSurface, .215, .096, 7, '#eee3ca');
  paperCups(shelf, -.627, lowerSurface, .205, .098, 5, '#dcc5a1');
  paperCups(shelf, -.393, lowerSurface, .214, .089, 6, '#ead8b8');
  for (const [x, z, size, h] of [
    [-.153, .205, .078, .127], [.048, .220, .072, .104], [.235, .243, .078, .154],
    [.403, .187, .078, .118], [.590, .211, .088, .270], [.805, .190, .092, .313]
  ]) {
    glassCup(shelf, x, lowerSurface, z, size, h);
    if (h > .2) {
      for (const height of [.09, .168, .234]) {
        const ring = size * (.83 + .15 * height / h);
        lathe(shelf, '#c3c9b7', [[ring - .008, height], [ring + .005, height], [ring + .006, height + .014]], x, lowerSurface, z, 10, false);
      }
    }
  }
  return { shelf, speaker: speaker.localToWorld(new THREE.Vector3(0, .14, .18)) };
}

function undercounterOven(parent, x) {
  const oven = groupAt(parent, x, .156, -.315);
  box(oven, '#858781', 0, .458, 0, 1.08, .917, .666);
  box(oven, '#a7aaa1', 0, .439, .337, 1.063, .835, .055);
  box(oven, '#3e4643', 0, .385, .376, .920, .644, .039);
  box(oven, '#59605a', 0, .378, .399, .760, .462, .018);
  box(oven, '#353f3e', 0, .385, .411, .673, .373, .011);
  for (const y of [.288, .375, .460]) box(oven, '#7b8375', 0, y, .422, .628, .023, .018);
  box(oven, '#667370', -.256, .378, .427, .041, .298, .011);
  for (const x of [-.337, .337]) box(oven, '#5a6159', x, .644, .425, .048, .040, .061);
  box(oven, '#bcbeb2', 0, .649, .468, .716, .048, .046);
  box(oven, '#b6b6ac', 0, .799, .367, 1.027, .155, .049);
  box(oven, '#373e3c', -.034, .805, .395, .251, .076, .020);
  for (const x of [-.319, .263, .410]) {
    cylinder(oven, '#464d48', x, .803, .417, .047, .040, 10).rotation.x = Math.PI / 2;
    box(oven, '#ccc7aa', x, .820, .440, .010, .025, .009);
  }
  box(oven, '#d3a970', -.036, .804, .409, .087, .017, .008);
}

function worktopMicrowave(parent, x, y, z) {
  const unit = groupAt(parent, x, y, z);
  box(unit, '#a0a59d', 0, .250, 0, .992, .458, .478);
  box(unit, '#c4c6b9', 0, .475, 0, .953, .025, .445);
  box(unit, '#585d55', 0, .033, 0, .913, .059, .418);
  box(unit, '#bfc3b9', 0, .247, .248, .978, .417, .048);
  box(unit, '#3a4643', -.128, .251, .276, .673, .329, .036);
  box(unit, '#4e605c', -.150, .247, .297, .516, .258, .013);
  box(unit, '#697a73', -.277, .285, .306, .178, .124, .009);
  for (const y of [.160, .185, .214]) box(unit, '#48534f', -.143, y, .306, .491, .010, .011);
  box(unit, '#d0d0c3', .175, .252, .312, .030, .254, .038);
  box(unit, '#343c38', .346, .347, .276, .187, .086, .017);
  for (const x of [.320, .348, .375]) box(unit, '#c1d1a3', x, .350, .289, .015, .023, .010);
  for (const y of [.239, .171]) box(unit, '#e1dfcf', .347, y, .279, .120, .028, .023);
  for (let i = 0; i < 5; i++) box(unit, '#686e63', -.495, .356, -.164 + i * .059, .013, .015, .035);
}

function worktopBlender(parent, x, y, z, color, scale = 1) {
  const blender = groupAt(parent, x, y, z);
  blender.scale.setScalar(scale);
  box(blender, '#555953', 0, .053, 0, .441, .082, .388);
  box(blender, color, 0, .125, -.005, .423, .159, .371);
  box(blender, '#4c5350', 0, .124, .188, .282, .116, .039);
  for (const x of [-.061, .067]) {
    cylinder(blender, '#d1cebc', x, .127, .215, .033, .018, 10).rotation.x = Math.PI / 2;
    box(blender, '#727c70', x, .128, .227, .018, .014, .008);
  }
  cylinder(blender, '#474e48', 0, .208, -.025, .140, .074, 8);
  const jug = groupAt(blender, 0, 0, -.025);
  lathe(jug, glassware, [[.103, .237], [.132, .355], [.159, .602], [.147, .615]], 0, 0, 0, 8, false).renderOrder = 2;
  cylinder(jug, '#879086', 0, .253, 0, .105, .037, 8);
  box(jug, '#c3c5ae', 0, .279, 0, .131, .021, .049);
  for (const side of [-1, 1]) {
    rod(jug, '#9fae9f', [side * .081, .256, .068], [side * .123, .588, .093], .014, 5, false);
  }
  rod(jug, '#8c9a8c', [.131, .545, 0], [.221, .522, 0], .024, 6, false);
  rod(jug, '#8c9a8c', [.221, .522, 0], [.212, .372, 0], .024, 6, false);
  rod(jug, '#8c9a8c', [.212, .372, 0], [.124, .354, 0], .024, 6, false);
  cylinder(jug, '#565d53', 0, .612, 0, .171, .043, 8);
  cylinder(jug, '#9b9c8c', 0, .642, 0, .078, .023, 8);
}

function washStation(parent, { x, y, z, width, depth }) {
  const sink = groupAt(parent, x, y, z);
  const halfWidth = width / 2;
  const halfDepth = depth / 2;
  box(sink, '#737f79', 0, -.174, 0, width - .065, .034, depth - .061);
  for (const side of [-1, 1]) {
    box(sink, '#8a958c', side * (halfWidth - .018), -.082, 0, .044, .169, depth);
    box(sink, '#9fa89e', 0, -.082, side * (halfDepth - .018), width, .169, .043);
    box(sink, '#cdd2c5', side * halfWidth, .008, 0, .056, .024, depth + .058);
    box(sink, '#c0c8bc', 0, .008, side * halfDepth, width, .026, .059);
  }
  cylinder(sink, '#b4bfb0', -.134, -.150, -.034, .065, .014, 10);
  for (const side of [-1, 0, 1]) box(sink, '#535e56', -.134 + side * .023, -.141, -.034, .012, .006, .055);
  cylinder(sink, '#8c9c92', .235, .030, -.315, .058, .056, 10);
  addMesh(sink, roundedPipe([[.235,.041,-.315], [.235,.398,-.315], [.235,.481,-.241],
    [.192,.485,.023], [.192,.401,.071]], .026, .085), '#bfc8bd', 0, 0, 0, false);
  rod(sink, '#868f87', [.235,.090,-.314], [.337,.186,-.303], .016, 6, false);
  cylinder(sink, '#869389', .192, .399, .071, .033, .042, 9);
}

function buildBackCounter(parent, backWall) {
  const front = backZ + .78;
  const prep = groupAt(parent, 0, 0, front);
  const left = -3.94;
  const right = 1.42;
  const width = right - left;
  const center = (left + right) / 2;
  const surface = counterTop.level;
  const sink = { x: .57, y: surface, z: -.337, width: .95, depth: .50 };
  const sinkLeft = sink.x - sink.width / 2;
  const sinkRight = sink.x + sink.width / 2;
  const wood = mapped(oakTexture('#bb9671', ['#c6a17b', '#b68d65', '#c19b74'], 2201));
  const tiles = canvasTexture(152, 32, ctx => {
    ctx.fillStyle = '#bdb09b';
    ctx.fillRect(0, 0, 152, 32);
    for (let x = 0; x < 152; x += 8) {
      ctx.fillStyle = ['#e9ddc7', '#e2d5c1', '#e5d9c3'][(x / 8) % 3];
      ctx.fillRect(x, 1, 7, 30);
      ctx.fillStyle = '#f0e5d1';
      ctx.fillRect(x, 1, 1, 30);
    }
  });
  plane(backWall, mapped(tiles), center, 1.534, .087, width, .713).receiveShadow = true;

  box(prep, '#786854', center, .088, -.341, width - .08, .16, .630);
  for (const [a, b, top] of [[left, sinkLeft, 1.12], [sinkLeft, sinkRight, .957], [sinkRight, right, 1.12]]) {
    box(prep, '#a88360', (a + b) / 2, (top + .126) / 2, -.358, b - a, top - .126, .664);
  }
  for (const [x, w, n] of [[-3.303, 1.123, 3], [-1.154, .914, 2], [-.184, .986, 1], [.908, .978, 1]]) {
    const height = .925 / n;
    for (let i = 0; i < n; i++) {
      const y = .613 + (i - (n - 1) / 2) * height;
      box(prep, wood, x, y, -.016, w, height - .020, .041);
      box(prep, '#76634f', x, y + height / 2 - .083, .016, .232, .030, .039);
      box(prep, '#b4a38b', x, y + height / 2 - .077, .036, .217, .015, .011);
    }
  }
  undercounterOven(prep, -2.218);
  const topBack = prepTop.back - front;
  const topFront = prepTop.front - front;
  for (const [a, b] of [[prepTop.left, sinkLeft], [sinkRight, prepTop.right]]) {
    counterSlab(prep, (a + b) / 2, surface, (topBack + topFront) / 2, b - a, topFront - topBack);
  }
  const near = sink.z + sink.depth / 2;
  const far = sink.z - sink.depth / 2;
  for (const [a, b] of [[near, topFront], [topBack, far]]) {
    counterSlab(prep, sink.x, surface, (a + b) / 2, sink.width, b - a);
  }
  box(prep, '#efc69b', center, surface - .027, .044, width + .065, .039, .020);

  const goods = groupAt(prep);
  worktopMicrowave(goods, -2.276, surface, -.376);
  worktopBlender(goods, -1.371, surface, -.333, '#dfd7c4');
  worktopBlender(goods, -.786, surface, -.398, '#a7aaa0', .91);
  for (let i = 0; i < 5; i++) {
    cylinder(goods, i % 2 ? '#e8dec6' : '#d7c7ae', -3.296, surface + .025 + i * .024, -.318, .219, .026, 13, .183);
  }
  washStation(goods, sink);
  box(goods, '#7f8b80', -.205, surface + .026, -.294, .422, .040, .386);
  for (let i = 0; i < 3; i++) {
    const x = -.330 + i * .104;
    const plate = cylinder(goods, '#e7dfca', x, surface + .183, -.295, .133, .024, 12);
    plate.rotation.z = Math.PI / 2 - .12;
  }
  cylinder(goods, '#b3ad70', 1.231, surface + .109, -.503, .062, .195, 8, .073);
  cylinder(goods, '#f1e1be', 1.231, surface + .223, -.503, .036, .052, 8);
  box(goods, '#e5d8b7', 1.247, surface + .252, -.503, .134, .022, .042);
  box(parent, '#9f9480', -.946, .015, front + .449, 4.41, .019, .488, false).receiveShadow = true;
  for (const z of [front + .224, front + .674]) box(parent, '#827a6c', -.946, .026, z, 4.39, .009, .023, false);
  return goods;
}

function buildRearPrep(parent) {
  const nook = groupAt(parent, (rear.left + rear.right) / 2, 0, backZ - rear.depth);
  const top = 1.012;
  box(nook, '#70665a', 0, .076, .355, 2.098, .132, .562);
  box(nook, '#aa8c69', 0, .550, .362, 2.140, .853, .559);
  box(nook, '#d0a877', 0, .977, .366, 2.172, .070, .604);
  for (const x of [-.679, .039, .745]) {
    box(nook, x > .5 ? '#999e92' : '#bd9b74', x, .544, .659, .668, .815, .033);
    box(nook, '#777d72', x, .857, .690, .208, .028, .047);
  }
  for (const y of [.186, .220, .254]) box(nook, '#747c72', .745, y, .681, .469, .016, .013);
  for (const x of [-.996, .680]) {
    for (const z of [.136, .544]) box(nook, '#767970', x, 1.581, z, .043, 1.146, .046);
  }
  for (const y of [1.417, 2.032]) box(nook, '#b68d62', -.158, y, .340, 1.704, .068, .441);

  for (let i = 0; i < 3; i++) {
    const y = top + .030 + i * .035;
    box(nook, i % 2 ? '#92978b' : '#82877c', -.54, y, .368, .712, .032, .399);
    box(nook, '#bdc0ad', -.54, y + .010, .561, .716, .017, .024);
  }
  box(nook, '#afa08c', .442, top + .047, .408, .481, .076, .328);
  box(nook, '#5f6359', .442, top + .053, .579, .416, .055, .020);
  box(nook, '#d6d6ba', .430, top + .053, .591, .134, .026, .009);
  for (const [i, x] of [-.789, -.435, -.074, .302].entries()) {
    const fill = ['#ad8b63', '#d9c38d', '#a1a688', '#bc9f76'][i];
    const height = .192 + (i % 2) * .071;
    const y = 1.451 + height / 2;
    box(nook, fill, x, y, .344, .277, height, .246);
    box(nook, '#dfd7bf', x, y - .018, .470, .170, .061, .015);
    box(nook, '#a49d87', x - .018, y -.013, .480, .085, .016, .007);
    box(nook, '#ded6be', x, y + height / 2, .344, .296, .027, .266);
  }
  paperCups(nook, -.737, 2.067, .345, .091, 4, '#d1b38d');
  paperCups(nook, -.495, 2.067, .355, .087, 6, '#e6d6b5');
  for (const [x, height] of [[-.187,.142],[.035,.174],[.254,.162],[.476,.194]]) glassCup(nook, x, 2.069, .342, .080, height);
}

function countertopDisplay(parent) {
  const surface = 1.183;
  const napkins = groupAt(parent, -1.938, surface, -4.480);
  box(napkins, '#252f29', 0, .129, 0, .492, .246, .347);
  box(napkins, '#4a5140', .17, .160, -.017, .15, .246, .322);
  box(napkins, '#232622', 0, .258, -.027, .451, .043, .286);
  box(napkins, '#ded0ae', -.015, .285, .025, .335, .054, .237);
  box(napkins, '#ffefd1', -.014, .311, .035, .327, .018, .232);
  box(napkins, '#f5e7c8', -.015, .218, .177, .180, .173, .030);
  box(napkins, '#d8c8a6', -.020, .142, .196, .137, .037, .015);

  const bell = groupAt(parent, -1.793, surface, -4.876);
  box(bell, '#272925', 0, .042, 0, .270, .076, .243);
  box(bell, '#5b6056', 0, .082, 0, .251, .028, .223);
  cylinder(bell, '#33332b', 0, .108, .020, .102, .035, 10, .116);
  cylinder(bell, '#c1b7a4', 0, .135, .020, .086, .038, 10, .092);
  cylinder(bell, '#f2dbc1', 0, .158, .020, .070, .011, 10);
  box(bell, '#a29266', -.080, .069, .123, .027, .016, .010);

  const menu = groupAt(parent, -1.389, surface, -4.466);
  menu.scale.x = .86;
  box(menu, '#4b3a2d', 0, .024, -.070, .593, .045, .279);
  rod(menu, '#40392f', [-.161, .040, -.153], [-.161, .384, .007], .017, 5);
  rod(menu, '#40392f', [.166, .040, -.153], [.166, .384, .007], .017, 5);
  const board = groupAt(menu, 0, .380, .043);
  board.rotation.x = -.10;
  box(board, '#453c30', 0, 0, 0, .602, .717, .045);
  box(board, '#9d8667', 0, -.016, .025, .556, .650, .015);
  const print = canvasTexture(52, 66, ctx => {
    ctx.fillStyle = '#eee8d4';
    ctx.fillRect(0, 0, 52, 66);
    ctx.fillStyle = '#57584e';
    ctx.fillRect(24, 4, 5, 5);
    ctx.fillRect(22, 5, 9, 3);
    ctx.fillRect(18, 12, 17, 2);
    ctx.fillStyle = '#a29881';
    ctx.fillRect(5, 17, 42, 1);
    ctx.fillRect(5, 58, 42, 1);
    for (const x of [6, 28]) for (let i = 0; i < 9; i++) {
      ctx.fillStyle = i % 4 === 0 ? '#7c7664' : '#b1a78e';
      ctx.fillRect(x, 21 + i * 4, 11 + (i * 3 % 4), 1);
      ctx.fillRect(x + 16, 21 + i * 4, 3, 1);
    }
  });
  plane(board, mapped(print), 0, -.014, .034, .539, .631);
  box(board, '#34362c', 0, .341, .044, .178, .064, .049);
  box(board, '#696556', 0, .371, .032, .073, .032, .038);
  const id = 'counter-menu-board';
  tagOutlineMeshes(board, id);

  const browns = ['#544037', '#644634', '#513d31', '#68503b'];
  for (let i = 0; i < browns.length; i++) {
    const jar = groupAt(parent, -.978 + i * .239, surface, -4.555);
    jar.scale.set(.88, 1, .86);
    const height = .279 + (i % 2) * .017;
    cylinder(jar, '#665745', 0, .019, 0, .127, .039, 10, .119);
    cylinder(jar, browns[i], 0, height * .49, 0, .110, height - .045, 10, .105);
    const shell = lathe(jar, glassware, [
      [.119, .028], [.128, .053], [.127, height - .011], [.114, height + .006]
    ], 0, 0, 0, 10, false);
    shell.renderOrder = 2;
    cylinder(jar, '#7b6f57', 0, height + .013, 0, .125, .035, 10);
    cylinder(jar, '#c7bda0', 0, height + .035, 0, .118, .016, 10);
    box(jar, '#e3d9bd', 0, .117, .127, .171, .099, .012);
    box(jar, '#7c6f59', -.014, .136, .135, .107, .014, .011);
    box(jar, '#a09476', .012, .110, .136, .113, .008, .010);
    box(jar, '#a19277', -.070, .220, .107, .025, .069, .013);
    box(jar, '#a99271', .076, .222, .091, .023, .046, .018);
  }

  // Keep a pick volume where the clipboard will be after the counter is batched.
  board.updateWorldMatrix(true, false);
  const mesh = new THREE.Mesh(new THREE.BoxGeometry(.602, .717, .084));
  mesh.matrixAutoUpdate = false;
  mesh.matrix.copy(board.matrixWorld).multiply(new THREE.Matrix4().makeTranslation(0, 0, .012));
  mesh.updateMatrixWorld(true);
  return { id, mesh, anchor: board.localToWorld(new THREE.Vector3(0, .17, .047)) };
}

const counterVarnish = new THREE.MeshLambertMaterial({ color: '#bc8f62', flatShading: true });
counterVarnish.userData.counterFinish = true;

function counterSlab(parent, x, surface, z, width, depth) {
  box(parent, '#a97b52', x, surface - .031, z, width, .062, depth);
  const color = surface === counterTop.level ? counterVarnish : '#bd9367';
  const top = plane(parent, color, x, surface + .0015, z, width, depth);
  top.rotation.x = -Math.PI / 2;
  top.receiveShadow = true;
}

function finishCounterSection(parent, woods, left, right, surface, front, depth) {
  const x = (left + right) / 2;
  const width = right - left;
  const z = front - depth / 2;
  const bottom = .107;
  const top = surface - .061;
  const panels = Math.round(width / 1.30);
  const panelWidth = (width - .080) / panels;
  for (let i = 0; i < panels; i++) {
    const at = x + (i - (panels - 1) / 2) * panelWidth;
    box(parent, woods[i % woods.length], at, (bottom + top) / 2, front - .043, panelWidth - .032, top - bottom, .042);
  }
  const end = left === counterTop.left ? left + .039 : right - .039;
  box(parent, woods[1], end, (bottom + top) / 2, z, .042, top - bottom, depth - .081);
  box(parent, '#886446', x, surface - .079, z, width - .023, .033, depth - .029);
  counterSlab(parent, x, surface, z, width, depth);
  box(parent, '#c59970', x, surface - .016, front - .003, width - .016, .023, .008);
}

function displayDrink(parent, x, y, z, variant) {
  const [body, cap] = [
    ['#b86c43', '#eee0bc'], ['#76945a', '#d8dcb8'], ['#d0994d', '#faf0c9'],
    ['#b97672', '#f1d8bc'], ['#746453', '#b5a17d'], ['#8b9d97', '#dedacd']
  ][variant % 6];
  const height = variant % 2 ? .213 : .187;
  const drink = groupAt(parent, x, y, z);
  cylinder(drink, '#655648', 0, .013, 0, .065, .023, 8, .058);
  cylinder(drink, body, 0, height / 2, 0, .063, height - .031, 8);
  cylinder(drink, body, 0, height - .008, 0, .035, .033, 8, .063);
  cylinder(drink, cap, 0, height + .019, 0, .038, .028, 8);
  box(drink, '#f1e3bf', 0, height * .49, .057, .087, .059, .017);
  box(drink, body, 0, height * .49, .066, .039, .017, .009);
  box(drink, '#f2dcb7', -.038, height * .79, .044, .013, .031, .014);
}

function displayTart(parent, x, y, z, variant) {
  const fruit = ['#a75351', '#b17548', '#694c5b'][variant % 3];
  cylinder(parent, '#a87749', x, y + .033, z, .098, .060, 10, .083);
  cylinder(parent, '#dfad6f', x, y + .060, z, .100, .026, 10, .096);
  cylinder(parent, '#f2d09a', x, y + .076, z, .077, .016, 10);
  for (const [dx, dz] of [[-.035, .023], [.026, .035], [.002, -.033]]) {
    cylinder(parent, fruit, x + dx, y + .093, z + dz, .024, .025, 6, .028);
  }
  box(parent, '#a0a06a', x + .033, y + .108, z - .019, .037, .011, .019);
}

function displayCake(parent, x, y, z, variant) {
  if (variant % 2 === 0) {
    pastry(parent, x, y, z, 1, -.14);
    return;
  }
  const slice = groupAt(parent, x, y, z, .25);
  const layers = [
    ['#b78a62', .029, .052], ['#f5e7ca', .065, .022], ['#cb9382', .085, .019],
    ['#e6b495', .105, .021], ['#faedcc', .129, .029]
  ];
  for (const [color, at, thickness] of layers) {
    const layer = cylinder(slice, color, 0, at, 0, .118, thickness, 3);
    layer.scale.set(.93, 1, .97);
  }
  cylinder(slice, '#b65f56', .008, .152, -.014, .043, .030, 7, .033);
  box(slice, '#f3c29c', -.009, .164, .002, .024, .009, .024);
}

const displayGlass = new THREE.MeshBasicMaterial({
  color: '#e2ebda', transparent: true, depthWrite: false, opacity: .10, side: THREE.DoubleSide
});
const displayGleam = new THREE.MeshBasicMaterial({
  color: '#fff9dc', transparent: true, depthWrite: false, opacity: .47
});

function buildDisplayCase(parent, { x, y, z, width, depth, height, shelves }) {
  const display = groupAt(parent, x, y, z);
  const halfWidth = width / 2;
  const halfDepth = depth / 2;
  box(display, ink.glassFrame, 0, .028, 0, width, .055, depth);
  box(display, '#eee6cf', 0, .059, 0, width - .037, .022, depth - .024);
  for (const side of [-1, 1]) {
    const edgeX = side * (halfWidth - .022);
    const edgeZ = side * (halfDepth - .022);
    box(display, ink.glassFrame, edgeX, height / 2, -edgeZ, .046, height, .048);
    box(display, ink.glassFrame, edgeX, height / 2, edgeZ, .046, height, .048);
    box(display, '#e0d9c4', edgeX, height / 2, halfDepth - .008, .020, height - .074, .024);
    box(display, '#c7c5b3', edgeX, height - .020, 0, .046, .048, depth);
    box(display, '#d9d3be', 0, height - .020, edgeZ, width, .049, .055);
    plane(display, displayGlass, edgeX, height / 2, 0, depth - .039, height - .072).rotation.y = Math.PI / 2;
    plane(display, displayGlass, 0, height / 2, edgeZ + side * .009, width - .049, height - .072);
  }
  plane(display, displayGlass, 0, height - .025, 0, width - .046, depth - .047).rotation.x = -Math.PI / 2;

  for (const [level, stock] of shelves) {
    box(display, '#b2ab97', 0, level, 0, width - .052, .025, depth - .062);
    box(display, '#f0e8d0', 0, level + .004, halfDepth - .027, width - .052, .018, .022);
    box(display, '#a08b74', 0, level + .019, .012, width - .17, .015, depth - .16);
    for (const [i, item] of stock.entries()) {
      const itemX = (i - (stock.length - 1) / 2) * (width - .22) / stock.length;
      const itemZ = .082 + (i % 3 - 1) * .032;
      const top = level + .027;
      if (item === 'tart') displayTart(display, itemX, top, itemZ, i);
      else if (item === 'cake') displayCake(display, itemX, top, itemZ, i);
      else if (item === 'drink') displayDrink(display, itemX, top, itemZ, i);
      else pastry(display, itemX, top, itemZ, item === 'bun' ? 2 : 0, (i % 3 - 1) * .16);
    }
  }

  for (const [offset, thickness, length] of [[-.28, .028, .60], [-.21, .014, .52], [.26, .024, .44]]) {
    const reflection = plane(display, displayGleam, width * offset, height * .53, halfDepth - .005, thickness, height * length);
    reflection.rotation.z = -.73;
    reflection.renderOrder = 1;
  }
}

function buildCounter(parent, backWall, leafMaterials) {
  const g = groupAt(parent);
  const woods = [
    mapped(counterOak('#c5a17b', 971)),
    mapped(counterOak('#cba881', 632)),
    mapped(counterOak('#c3a079', 239))
  ];

  const { left, split: step, right, front, depth, displayLevel: dessertSurface, level: counterSurface } = counterTop;
  const centerZ = front - depth / 2;
  const lowerBodyTop = dessertSurface - .08;
  const upperBodyTop = counterSurface - .08;
  const width = right - left;
  box(g, ink.woodDark, 0, .072, centerZ, width - .15, .142, depth - .16);
  box(g, '#946d4b', 0, (lowerBodyTop + .14) / 2, centerZ, width - .10, lowerBodyTop - .14, depth - .13);
  box(g, '#946d4b', (step + right - .05) / 2, (upperBodyTop + lowerBodyTop) / 2, centerZ,
    right - .05 - step, upperBodyTop - lowerBodyTop, depth - .13);
  finishCounterSection(g, woods, left, step, dessertSurface, front, depth);
  finishCounterSection(g, woods, step, right, counterSurface, front, depth);

  const stack = groupAt(g, -3.306, dessertSurface, front - .45);
  const lowerHeight = 1.08;
  buildDisplayCase(stack, {
    x: 0, y: 0, z: 0, width: 2.05, depth: .79, height: lowerHeight,
    shelves: [
      [.074, ['croissant', 'bun', 'croissant', 'cake', 'bun', 'croissant', 'bun']],
      [.394, ['tart', 'cake', 'tart', 'cake', 'cake', 'tart', 'cake']],
      [.714, ['drink', 'drink', 'drink', 'drink', 'drink', 'drink']]
    ]
  });
  buildDisplayCase(stack, {
    x: -.086, y: lowerHeight, z: -.065, width: 1.56, depth: .61, height: .60,
    shelves: [
      [.074, ['croissant', 'tart', 'bun', 'cake', 'tart']],
      [.309, ['croissant', 'cake', 'drink', 'tart', 'drink']]
    ]
  });

  const goods = groupAt(g);
  const espresso = groupAt(goods, 1.58, 1.19, -4.83);
  for (const x of [-.68, .68]) for (const z of [-.30, .30]) box(espresso, ink.dark, x, .051, z, .117, .098, .115);
  box(espresso, '#372f27', 0, .184, 0, 1.66, .23, .80);
  box(espresso, '#5b5147', 0, .56, 0, 1.74, .66, .77);
  box(espresso, '#adaca0', 0, .563, .385, 1.59, .518, .057);
  box(espresso, '#c5c1af', 0, .813, .41, 1.55, .034, .036);
  box(espresso, '#8b897d', 0, .357, .417, 1.51, .062, .031);
  box(espresso, '#716d61', -.75, .567, .422, .034, .50, .026);
  box(espresso, '#e9e0ce', .394, .683, .425, .548, .145, .027);
  for (let i = 0; i < 5; i++) box(espresso, ['#857a65','#948c76','#756b58'][i % 3], .199 + .096 * i, .682, .444, .039, i % 2 ? .067 : .036, .013);
  box(espresso, '#a78f70', -.47, .567, .427, .151, .026, .025);
  box(espresso, '#272623', 0, .901, 0, 1.72, .067, .72);
  box(espresso, '#e3dbc9', 0, .935, 0, 1.54, .023, .68);
  for (let i = 0; i < 5; i++) {
    const x = -.57 + i * .282;
    cup(espresso, x, .949, -.113 + (i % 2) * .18, { color: '#f4e8d1', scale: .77, sides: displayCupSides });
    if (i % 2 === 0) {
      cup(espresso, x, 1.048, -.112, { color: '#e9dbc4', scale: .76, handle: false, sides: displayCupSides });
    }
  }
  const grinder = groupAt(goods, 2.88, 1.19, -4.76);
  box(grinder, ink.dark, 0, .036, 0, .409, .078, .402);
  box(grinder, '#8d8d80', 0, .282, 0, .38, .46, .37);
  box(grinder, '#c4c1ac', 0, .287, .191, .282, .383, .024);
  box(grinder, '#514338', 0, .534, 0, .32, .066, .31);
  cylinder(grinder, '#574a3b', 0, .686, 0, .218, .258, 8, .127);
  cylinder(grinder, '#b2a388', 0, .804, 0, .22, .058, 8);
  cylinder(grinder, '#3c362c', 0, .846, 0, .244, .047, 8);

  const menuBoard = countertopDisplay(goods);
  buildPlant(goods, leafMaterials, 231, 3.78, -4.79, .48, '#88654c', counterSurface + .002);
  const { shelf, speaker } = counterShelf(backWall);
  const prep = buildBackCounter(parent, backWall);
  for (const group of [goods, prep]) group.traverse(mesh => {
    if (mesh.isMesh) mesh.layers.enable(counterReflectionLayer);
  });
  const shadows = bakeCounterShadows([goods], [stack], [prep, shelf]);
  buildRearPrep(parent);
  return { speaker, menuBoard, shadows };
}

function bench(parent, id, name, x, z, length) {
  const g = groupAt(parent, x, 0, z);
  box(g, ink.woodDark, 0, .047, 0, .75, .092, length);
  box(g, ink.wood, 0, .251, 0, .79, .414, length);
  const cushions = Math.max(1, Math.round(length / .8));
  const seats = [];
  const facing = -Math.sign(x) * Math.PI / 2;
  const inward = -Math.sign(x) * .045;
  for (let i = 0; i < cushions; i++) {
    const offset = (i + .5) * length / cushions - length / 2;
    const section = groupAt(g, 0, 0, offset);
    const seatId = id + '-' + (i + 1);
    box(section, i % 2 ? '#cc986c' : '#d4a178', 0, .256, 0, .807, .395, length / cushions - .025);
    box(section, '#aa805e', 0, .474, 0, .821, .080, length / cushions - .018);
    box(section, '#eadcc4', 0, .524, 0, .830, .089, length / cushions - .027);
    box(section, '#f5ead7', 0, .569, 0, .786, .027, length / cushions - .064);
    tagOutlineMeshes(section, seatId);
    seats.push({
      id: seatId, name: cushions === 1 ? name : name + ' ' + (i + 1),
      x: x + inward, z: z + offset, heading: facing,
      height: .58, kind: 'bench'
    });
  }
  return seats;
}

function table(parent, x, z, radius, depth) {
  const g = groupAt(parent, x, 0, z);
  const topY = .943;
  const topThickness = depth ? .020 : .024;
  if (!depth) {
    cylinder(g, ink.metal, 0, .056, 0, .30, .070, 32);
    cylinder(g, '#a99479', 0, .109, 0, .265, .044, 32, .299);
    cylinder(g, ink.metal, 0, .474, 0, .053, .78, 16);
    cylinder(g, ink.metalLight, -.026, .467, .026, .019, .72, 5);
    const top = groupAt(g);
    // Keep the tabletop circular after the cafe's interior is scaled along x.
    top.scale.z = room.widthScale;
    const sides = 72;
    const lowerSeam = [radius + .006, .881];
    const upperSeam = [radius - .007, .948];
    const surfaceY = topY + topThickness / 2;
    lathe(top, ink.tableRim, [
      [0, .8395], [radius * .955, .8395], [radius - .016, .853], lowerSeam
    ], 0, 0, 0, sides);
    lathe(top, ink.tableEdge, [
      lowerSeam, [radius + .013, .901], [radius + .011, .923], [radius + .004, .937], upperSeam
    ], 0, 0, 0, sides);
    lathe(top, ink.white, [
      upperSeam, [radius - .023, surfaceY], [0, surfaceY]
    ], 0, 0, 0, sides);
  } else {
    for (const signX of [-1, 1]) for (const signZ of [-1, 1]) {
      const endX = signX * (radius / 2 - .109);
      const endZ = signZ * (depth / 2 - .139);
      rod(g, ink.metal, [endX * 1.09, .025, endZ * 1.06], [endX, .88, endZ], .038);
      rod(g, ink.metalLight, [endX * 1.09 + .018, .045, endZ * 1.06], [endX + .017, .85, endZ], .014);
    }
    box(g, ink.tableRim, 0, .876, 0, radius, .063, depth);
    box(g, ink.tableEdge, 0, .918, 0, radius + .026, .041, depth + .021);
    box(g, ink.white, 0, topY, 0, radius - .012, topThickness, depth - .014);
  }
  const diameter = 2 * (radius - .023) * room.widthScale;
  const surfaceSize = depth ? [(radius - .012) * room.widthScale, depth - .014] : [diameter, diameter];
  return { x: x * room.widthScale, y: topY + topThickness / 2, z, radius: depth ? radius / 2 : radius * room.widthScale, depth, surfaceSize };
}

function chair(parent, seat, tan) {
  const g = groupAt(parent, seat.x, 0, seat.z, seat.heading);
  for (const x of [-1, 1]) {
    rod(g, ink.metal, [x * .276, .016, .249], [x * .231, .56, .201], .030);
    rod(g, ink.metalLight, [x * .276 + .014, .039, .256], [x * .231 + .013, .547, .208], .010);
    rod(g, ink.metal, [x * .258, .023, -.264], [x * .246, 1.05, -.249], .030);
    rod(g, ink.metalLight, [x * .258 + .014, .037, -.251], [x * .246 + .013, 1.05, -.239], .010);
    rod(g, ink.metal, [x * .258, .296, -.263], [x * .258, .317, .227], .017);
  }
  const rim = cylinder(g, ink.welt, 0, .508, 0, .316, .055, 14);
  rim.scale.z = .932;
  const cushion = cylinder(g, tan ? ink.seatTan : ink.seat, 0, .550, 0, .314, .057, 14, .316);
  cushion.scale.z = .932;
  const face = cylinder(g, tan ? '#d8a478' : '#f2e2c4', 0, .582, 0, .297, .012, 14);
  face.scale.z = .925;
  // The bent oak back is traced as a continuous curved solid.
  const shape = new THREE.Shape();
  const points = [];
  for (let i = 0; i <= 10; i++) {
    const u = i / 5 - 1;
    points.push([u * .36, .360 - u * u * .156]);
  }
  shape.moveTo(points[0][0], points[0][1] + .041);
  for (const [x, z] of points.slice(1)) shape.lineTo(x, z + .041);
  for (const [x, z] of [...points].reverse()) shape.lineTo(x, z - .038);
  shape.closePath();
  for (const [y, height, color] of [[.975, .040, ink.woodDark], [1.015, .095, ink.wood], [1.11, .030, ink.woodLight]]) {
    const board = addMesh(g, new THREE.ExtrudeGeometry(shape, { depth: height, bevelEnabled: false }), color, 0, y, 0);
    board.rotation.x = -Math.PI / 2;
  }
  tagOutlineMeshes(g, seat.id);
}

function furniture(parent, leafMaterials) {
  const seats = [];
  const east = -Math.PI / 2;
  const west = Math.PI / 2;

  const benchEntries = [
    ['window', 'window-bench', '창가 벤치', -4.20, 3.06, 2.57],
    ['wall', 'lower-bench', '왼쪽 테이블 벤치', -4.20, -.60, .86],
    ['long', 'counter-bench', '카운터 옆 벤치', 4.20, -2.35, 2.66],
    ['right', 'right-bench', '오른쪽 벽 벤치', 4.20, 2.54, 1.96]
  ];

  const tabletops = new Map();
  for (const conf of [
    { id: 'window', radius: .73, chairs: [['window-a', '창가 A', -2.75, 1.86, -.19], ['window-b', '창가 B', -2.96, 4.02, Math.PI]] },
    { id: 'wall', radius: .70, chairs: [['wall-a', '왼쪽 벽 A', -1.99, -.71, east]] },
    { id: 'counter', radius: .58, chairs: [['counter-a', '카운터 앞 A', -3.42, -3.63, 0], ['counter-b', '카운터 앞 B', -3.42, -1.86, Math.PI]] },
    { id: 'long', radius: 1.27, depth: 1.93, chairs: [['long-a', '긴 테이블 A', 2.03, -2.66, west], ['long-b', '긴 테이블 B', 2.03, -1.78, west]] },
    { id: 'right', radius: .76, chairs: [['right-a', '오른쪽 벽 A', 2.01, 1.99, west], ['right-b', '오른쪽 벽 B', 3.05, 3.10, Math.PI]] },
    { id: 'entry', radius: .55, chairs: [['entry-a', '입구 A', -1.00, 5.10, west], ['entry-b', '입구 B', .74, 5.10, east]] }
  ]) {
    const [x, z] = cafeTableCenters[conf.id];
    const tabletop = table(parent, x, z, conf.radius, conf.depth);
    tabletops.set(conf.id, tabletop);
    for (const [id, name, x, z, heading] of conf.chairs) {
      const seat = { id, name, x, z, heading, height: .58, kind: 'chair', tabletop };
      seats.push(seat);
      chair(parent, seat, (seats.length % 4) < 2);
    }
  }
  for (const [tableId, ...entry] of benchEntries) {
    for (const seat of bench(parent, ...entry)) seats.push({ ...seat, tabletop: tabletops.get(tableId) });
  }

  for (const [seed, x, z, size, pot] of [
    [251, -4.10, 5.08, 1.14, '#a18973'],
    [842, -4.10, 1.31, .85, '#99836e'],
    [486, 4.06, .08, 1.21, '#9a8570'],
    [951, 4.09, -3.94, .91, '#987b60'],
    [246, 4.10, 4.89, .95, '#a18e77']
  ]) {
    buildPlant(parent, leafMaterials, seed, x, z, size, pot);
  }
  return seats;
}

export function createCafeMap(scene) {
  const interior = groupAt(scene);
  interior.scale.x = room.widthScale;
  const { walls, neutralGlazing } = buildEnvelope(interior);
  const ceiling = buildCeiling(interior);
  const furnishings = groupAt(interior);
  const leafMaterials = [
    ['#354a35','#536c43','#829263'],
    ['#354a3c','#50694b','#6f8a63'],
    ['#2e4636','#425d3e','#7f965c']
  ].map(colors => mapped(leafTexture(colors), '#ffffff', { alphaTest: .5, side: THREE.DoubleSide }));
  const { speaker, menuBoard, shadows } = buildCounter(furnishings, walls.back.full, leafMaterials);
  interior.cafeCounterShadows = shadows;
  const seats = furniture(furnishings, leafMaterials).map(seat => ({ ...seat, x: seat.x * room.widthScale }));
  interior.roomFloorShadow = bakeCafeFloorShadow(furnishings, Object.values(walls).map(wall => wall.full));
  batch(furnishings, [...seats, menuBoard]);
  for (const { full, cut } of Object.values(walls)) {
    batch(full);
    batch(cut);
  }
  return {
    root: interior,
    seats,
    speaker,
    menuBoard: { ...menuBoard, slot: seats.length + 1 },
    setLampAppearance: ceiling.setLampAppearance,
    updateView(firstPerson, yaw, zoom) {
      const side = Math.sin(yaw);
      const depth = Math.cos(yaw);
      for (const [id, near] of Object.entries({ left: -side, right: side, back: -depth, front: depth })) {
        walls[id].full.visible = firstPerson || near < -.10;
        walls[id].cut.visible = !walls[id].full.visible;
      }
      neutralGlazing.visible = !firstPerson && walls.front.full.visible;
      ceiling.show(firstPerson, zoom);
    }
  };
}

export { addMesh, batch, box, buildPlant, canvasTexture, chair, cup, cupHandle, cylinder, displayCake, groupAt, lathe, leafTexture, mapped, plane, randomFrom, rod };

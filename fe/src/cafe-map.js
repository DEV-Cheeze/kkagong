import * as THREE from './vendor/three.module.min.js';
import { addMesh, batch, box, canvasTexture, cylinder, groupAt, lathe, mapped, offsetMeshDepth, plane, randomFrom, rod, roundedBlock, tagOutlineMeshes, tagPropContours } from './scene-mesh.js';
import { ink, leafTexture } from './cafe-materials.js';
import { chair } from './furniture/cafe-chair.js';
import { buildPlant } from './furniture/cafe-potted-plant.js';
import { buildCounterShelf } from './furniture/cafe-counter-shelf.js';
import { buildCounterCorner } from './furniture/cafe-counter-corner.js';
import { buildCafeCounterPromoPoster } from './furniture/cafe-counter-promo-poster.js';
import { buildCounterPendant } from './furniture/cafe-counter-pendant.js';
import { buildCounterHangingPlant } from './furniture/cafe-counter-hanging-plant.js';
import { buildWallHangingPlant } from './furniture/cafe-wall-hanging-plant.js';
import { buildCafeWallPoster } from './furniture/cafe-wall-poster.js';
import { buildCafePrepDishes } from './furniture/cafe-prep-dishes.js';
import { buildDisplayCase } from './furniture/cafe-display-case.js';
import { spillDisplayLight } from './furniture/cafe-display-lighting.js';
import { buildCafeSeating } from './cafe-seating.js';
import { cafeCeilingY, ceilingFixtureRise, ceilingLamps, ceilingRise, counterRailZ, railBackZ, railFrontZ, railsX, rearLampMount, room, windowCeilingBeam, windowRail } from './cafe-lighting.js';
import { prepareCafeStaticShadows } from './cafe-static-shadows.js';
import { captureStaticDraws } from './static-draw-ranges.js';
import { cafeRearInterior, cafeRoomInterior, shadeCafeBeam, shadeCafeCeilings, shadeCafeShelf, shadeCafeWall, shadeRoomTrim } from './cafe-room-shadows.js';
import { bakeCounterShadows, prepTop } from './counter-lighting.js';
import { bakeryDisplay, counterTop, dessertDisplay } from './cafe-counter-layout.js';
import { addCafeCounterPanel, buildCafeCounterSection, buildCafeCounterSlab } from './furniture/cafe-counter.js';
import { buildBakeryDisplay } from './furniture/cafe-bakery-display.js';
import { buildEspressoMachine } from './furniture/cafe-espresso-machine.js';
import { buildCoffeeGrinder } from './furniture/cafe-coffee-grinder.js';
import { buildCafeNapkinBox } from './furniture/cafe-counter-napkin-box.js';
import { buildCafeStrawHolder } from './furniture/cafe-counter-straw-holder.js';
import { buildCafeTeaJar } from './furniture/cafe-counter-tea-jar.js';
import { buildCafeOven, ovenWidth } from './furniture/cafe-oven.js';
import { buildCafeCoffeeRoaster } from './furniture/cafe-coffee-roaster.js';
import { buildCafeBeanSack } from './furniture/cafe-coffee-bean-sack.js';
import { buildCafeIceMaker } from './furniture/cafe-prep-ice-maker.js';
import { buildCafePrepRefrigerator } from './furniture/cafe-prep-refrigerator.js';
import { counterReflectionLayer } from './counter-mirror.js';
import { shadeCeramicCup } from './ceramic-shadows.js';
import { shadeCafePlant } from './cafe-plant-shadows.js';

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
const cafePlaster = '#faf8f4';
const wallThickness = .16;
const rearWallHalfThickness = .07;
const ceramicMaterials = new Map();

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

export function ceramicMaterial(color) {
  if (!ceramicMaterials.has(color)) ceramicMaterials.set(color, new THREE.MeshLambertMaterial({ color, flatShading: false }));
  return ceramicMaterials.get(color);
}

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
  floor.material = floor.material.clone();
  floor.material.userData.smoothLighting = true;
  floor.rotation.x = -Math.PI / 2;
  floor.receiveShadow = true;
  box(ground, '#cfb99f', 0, -.01, frontZ + .049, 8.9, .083, .25, false);

  const plaster = cafePlaster;
  const warmPlaster = '#f8f5ee';
  const wallCap = '#d0b597';
  const walls = {};
  const storefrontPlaster = [];
  for (const spec of [
    { id: 'back', x: 0, z: backZ, yaw: 0, length: 9.68, material: warmPlaster },
    { id: 'left', x: -wallX, z: roomCenterZ, yaw: Math.PI / 2, length: roomDepth + .16, material: plaster },
    { id: 'right', x: wallX, z: roomCenterZ, yaw: -Math.PI / 2, length: roomDepth + .16, material: plaster }
  ]) {
    const full = groupAt(scene, spec.x, 0, spec.z, spec.yaw);
    const cut = groupAt(scene, spec.x, 0, spec.z, spec.yaw);
    const side = spec.length / 2;
    const segments = spec.id === 'back' ? [[-side, rear.left], [rear.right, side]] : [[-side, side]];
    let sideWall;
    for (const [left, right] of segments) {
      const center = (left + right) / 2;
      const width = right - left;
      const wall = box(full, spec.material, center, wallH / 2, 0, width, wallH, wallThickness, false);
      const lateral = spec.id !== 'back';
      if (lateral) sideWall = wall;
      else {
        const returnSide = right === rear.left ? 'right' : 'left';
        joinRearWall(wall, returnSide);
        shadeCafeWall(wall, 'front', cafeRoomInterior, false, { returnSide });
      }
      wall.receiveShadow = true;
      box(full, ink.trim, center, .061, .095, width, .11, .043, false);
      box(full, '#e6d6bf', center, .128, .09, width, .036, .038, false);
      box(cut, spec.material, center, .096, 0, width, .19, .16, false);
      box(cut, wallCap, center, .203, 0, width, .039, .20, false);
      box(cut, ink.trim, center, .06, .087, width, .10, .038, false);
    }
    const rearSpace = spec.id === 'back' ? buildRearSpace(full, cut, ground) : null;
    box(full, wallCap, 0, wallH + .025, 0, spec.length + .025, .07, .23, false);
    walls[spec.id] = { full, cut, sideWall, rearSpace };
  }
  for (const sign of [-1, 1]) {
    const end = (frontZ - .20 - roomCenterZ) * sign;
    const reveal = box(walls[sign < 0 ? 'left' : 'right'].full, '#eee7dc', end,
      1.84 + ceilingRise / 2, .015, .30, 3.66 + ceilingRise, .26, false);
    storefrontPlaster.push({ mesh: reveal, sides: ['front', sign < 0 ? 'right' : 'left'],
      wall: { lateral: true, top: cafeRoomInterior.ceiling } });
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

function joinRearWall(wall, side) {
  const geometry = wall.geometry.clone();
  const { position } = geometry.attributes;
  const edge = side === 'right' ? .5 : -.5;
  // Join the opening to the inner wall face through the existing wall thickness.
  for (let i = 0; i < position.count; i++) {
    if (position.getX(i) === edge && position.getZ(i) < 0) {
      position.setX(i, edge + 2 * edge * rearWallHalfThickness / wall.scale.x);
    }
  }
  geometry.computeVertexNormals();
  wall.geometry = geometry;
}

function buildRearSpace(wall, cut, ground) {
  const width = rear.right - rear.left;
  const center = (rear.left + rear.right) / 2;
  const halfDepth = rear.depth / 2;
  const floor = groupAt(ground, center, 0, backZ - halfDepth);
  box(floor, ink.base, 0, -.270, 0, width + .20, .26, rear.depth + .16, false);
  box(floor, ink.lowerBase, 0, -.130, 0, width + .22, .12, rear.depth + .17, false);
  const surface = box(floor, '#d7c4a7', 0, -.051, 0, width + .17, .12, rear.depth + .14, false);
  surface.material = surface.material.clone();
  surface.material.userData.smoothLighting = true;
  surface.receiveShadow = true;
  const backWall = box(wall, cafePlaster, center, wallH / 2, -rear.depth, width + .17, wallH, .14, false);
  backWall.receiveShadow = true;
  const surfaces = [{ mesh: backWall, face: 'front' }];
  box(wall, '#ab9477', center, .092, -rear.depth + .082, width, .14, .045, false);
  box(cut, '#b29d82', center, .095, -rear.depth, width + .17, .19, .15, false);
  for (const x of [rear.left, rear.right]) {
    const side = box(wall, cafePlaster, x, wallH / 2, -halfDepth - wallThickness / 4,
      2 * rearWallHalfThickness, wallH, rear.depth - wallThickness / 2, false);
    side.receiveShadow = true;
    surfaces.push({ mesh: side, face: x === rear.left ? 'right' : 'left', lateral: true });
    box(cut, '#b29d82', x, .095, -halfDepth, .15, .19, rear.depth, false);
  }
  const vent = groupAt(wall, rear.right - .38, 2.43, -rear.depth + .107);
  cylinder(vent, '#777b70', 0, 0, 0, .163, .071, 12, .163, false).rotation.x = Math.PI / 2;
  cylinder(vent, '#4c5651', 0, 0, .041, .136, .018, 12, .136, false).rotation.x = Math.PI / 2;
  for (let i = -2; i <= 2; i++) box(vent, '#94998a', 0, i * .041, .052, .25 - Math.abs(i) * .035, .010, .009, false);
  return { surfaces, vent };
}

function buildWallDecor(walls) {
  const mount = (side, y, z) => groupAt(walls[side].full,
    (z - roomCenterZ) * (side === 'left' ? -1 : 1), y, .082);
  const random = randomFrom(8243);
  const posters = [0, 1, 2];
  const decor = { left: { plants: [], posters: [] }, right: { plants: [], posters: [] } };
  for (const [side, y, start, end] of [
    ['left', 2.54, -4.26, -2.92], ['right', 2.41, -2.72, -1.59], ['right', 2.40, 2.56, 3.58]
  ]) {
    const [design] = posters.splice(Math.floor(random() * posters.length), 1);
    const poster = mount(side, y, start + (end - start) * random());
    buildCafeWallPoster(poster, design, (random() - .5) * .052);
    decor[side].posters.push(poster);
  }
  for (const [index, [side, y, z]] of [
    ['left', 2.17, -.33], ['right', 2.38, 1.0], ['right', 2.43, 5.17]
  ].entries()) {
    const plant = mount(side, y, z);
    buildWallHangingPlant(plant, index);
    shadeCafePlant(plant);
    decor[side].plants.push(plant);
  }
  return decor;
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
  const full = groupAt(ceiling, 0, ceilingFixtureRise, 0);
  const ceilingLocalY = cafeCeilingY - ceilingFixtureRise;
  const roof = groupAt(scene);
  const roofMarks = groupAt(roof, 0, ceilingFixtureRise, 0);
  // Composite the translucent roof over the room without extending its silhouette.
  const roofOverlay = {
    transparent: true, depthWrite: false, premultipliedAlpha: true,
    blending: THREE.CustomBlending,
    blendSrc: THREE.DstAlphaFactor, blendDst: THREE.OneMinusSrcAlphaFactor,
    blendSrcAlpha: THREE.ZeroFactor, blendDstAlpha: THREE.OneFactor,
    userData: { sourceAtop: true }
  };
  const roofSurface = new THREE.MeshBasicMaterial({
    ...roofOverlay, color: cafePlaster, side: THREE.DoubleSide
  });
  const roofEdges = new THREE.MeshBasicMaterial({ ...roofOverlay, color: '#dedad1' });
  const roofFixtures = new THREE.MeshBasicMaterial({ ...roofOverlay, color: '#e4dfd5' });
  const join = .13;
  const roofPlane = plane(roof, roofSurface, 0, wallH + .125, roomCenterZ, 9.53, roomDepth + 2 * join);
  roofPlane.rotation.x = -Math.PI / 2;
  roofPlane.renderOrder = 5;
  for (const x of [-4.67, 4.67]) box(roof, roofEdges, x, wallH + .09, roomCenterZ, .085, .057, roomDepth + .32, false).renderOrder = 6;
  box(roof, roofEdges, 0, wallH + .09, frontZ + .12, 9.42, .057, .085, false).renderOrder = 6;
  for (const [left, right] of [[-4.71, rear.left], [rear.right, 4.71]]) {
    box(roof, roofEdges, (left + right) / 2, wallH + .09, backZ - .12,
      right - left, .057, .085, false).renderOrder = 6;
  }

  const mainCeiling = box(ceiling, cafePlaster, 0, cafeCeilingY + .07, roomCenterZ, 9.64, .14, roomDepth + 2 * join, false);
  mainCeiling.name = 'cafe-ceiling-slab';
  const rearCenter = (rear.left + rear.right) / 2;
  const rearCenterZ = backZ - (rear.depth + join) / 2;
  const rearWidth = rear.right - rear.left;
  const rearDepth = rear.depth - join;
  const rearCeiling = box(ceiling, cafePlaster, rearCenter, cafeCeilingY + .07, rearCenterZ, rearWidth + .13, .14, rearDepth, false);
  rearCeiling.name = 'cafe-rear-ceiling-slab';
  const rearRoof = plane(roof, roofSurface, rearCenter, wallH + .125, rearCenterZ, rearWidth + .12, rearDepth);
  rearRoof.rotation.x = -Math.PI / 2;
  rearRoof.renderOrder = 5;
  for (const x of [rear.left, rear.right]) {
    box(roof, roofEdges, x, wallH + .09, rearCenterZ, .085, .057, rearDepth, false).renderOrder = 6;
  }
  box(roof, roofEdges, rearCenter, wallH + .09, backZ - rear.depth, rearWidth + .13, .057, .085, false).renderOrder = 6;
  for (const [z, length, beamBottom] of [
    [counterTop.front - .04, .51, 3.704 - .29], [2.84, .51, 3.704 - .22],
    [windowCeilingBeam.z, windowCeilingBeam.depth, windowCeilingBeam.bottom - ceilingFixtureRise]
  ]) {
    const beam = box(full, cafePlaster, 0, (beamBottom + ceilingLocalY) / 2, z,
      9.32, ceilingLocalY - beamBottom, length, false);
    const trim = box(full, cafePlaster, 0, beamBottom - .008, z, 9.33, .036, length + .011, false);
    shadeCafeBeam(beam, trim);
    box(full, cafePlaster, 0, beamBottom + .013, z - length / 2, 9.31, .020, .020, false);
    box(roofMarks, roofFixtures, 0, 3.63, z, 9.27, .030, .12, false).renderOrder = 6;
  }

  const trackInset = '#e3e1d9';
  const bulbMaterials = [];
  const diffusers = [];
  const warmBulb = new THREE.Color('#fff9eb');
  const warmDiffuser = new THREE.Color('#ffefd5');
  const warmFilament = new THREE.Color('#fff4c9');
  const whiteBulb = new THREE.Color('#ffffff');
  const unlit = new THREE.Color('#aa9c85');
  const lensInDaylight = new THREE.Color();
  const unlitFilament = new THREE.Color('#52473c');
  const filamentInDaylight = new THREE.Color();
  const down = new THREE.Vector3(0, -1, 0);
  for (const fixture of ceilingLamps) {
    const bulb = bulbMaterials[fixture.group] ??= new THREE.MeshBasicMaterial({
      color: fixture.pendant ? warmFilament : warmBulb, toneMapped: false, userData: { independentExposure: true }
    });
    if (fixture.pendant) {
      buildCounterPendant(ceiling, fixture, cafePlaster, bulb);
      continue;
    }
    const diffuser = diffusers[fixture.group] ??= new THREE.MeshBasicMaterial({
      color: warmDiffuser, toneMapped: false, userData: { independentExposure: true }
    });
    const { mount, direction } = fixture;
    const lamp = groupAt(ceiling, ...mount);
    box(lamp, cafePlaster, 0, .043, 0, .086, .062, .085, false);
    const head = groupAt(lamp, 0, -.013, 0);
    head.quaternion.setFromUnitVectors(down, new THREE.Vector3(...direction));
    cylinder(head, cafePlaster, 0, -.015, 0, .074, .150, 16, .080, false);
    cylinder(head, cafePlaster, 0, -.036, 0, .073, .124, 16, .084, false);
    cylinder(head, trackInset, 0, -.103, 0, .085, .018, 16, .085, false);
    cylinder(head, diffuser, 0, -.115, 0, .076, .015, 9, .078, false);
    cylinder(head, bulb, 0, -.126, 0, .066, .012, 9, .071, false);
  }
  const railCenter = (railFrontZ + railBackZ) / 2;
  const railLength = railFrontZ - railBackZ;
  for (const x of railsX) {
    box(full, cafePlaster, x, 3.391, railCenter, .086, .048, railLength, false);
    box(full, trackInset, x - .015, 3.374, railCenter, .056, .020, railLength, false);
    for (const z of [railBackZ + .14, -5.59, -2.04, 1.20, 4.67]) {
      box(full, cafePlaster, x, (3.412 + ceilingLocalY) / 2, z, .025, ceilingLocalY - 3.412, .024, false);
      box(full, cafePlaster, x, ceilingLocalY - .012, z, .064, .026, .056, false);
    }
    box(roofMarks, roofFixtures, x, 3.415, railCenter, .060, .021, railLength, false).renderOrder = 6;
  }
  box(full, cafePlaster, .04, 3.299, counterRailZ, 7.54, .05, .078, false);
  box(full, trackInset, .04, 3.283, counterRailZ + .023, 7.51, .016, .034, false);
  for (const x of [-2.73, -.19, 2.87]) {
    box(full, cafePlaster, x, (3.322 + ceilingLocalY) / 2, counterRailZ, .024, ceilingLocalY - 3.322, .025, false);
  }
  const windowRailX = (windowRail.left + windowRail.right) / 2;
  const windowRailWidth = windowRail.right - windowRail.left;
  const windowRailY = windowRail.mountY + .054;
  box(ceiling, cafePlaster, windowRailX, windowRailY, windowRail.z, windowRailWidth, .038, .078, false);
  box(ceiling, trackInset, windowRailX, windowRailY - .016, windowRail.z, windowRailWidth - .032, .014, .044, false);
  for (const x of [windowRail.left + .12, -.36, windowRail.right - .12]) {
    box(ceiling, cafePlaster, x, windowRailY + .024, windowRail.z, .075, .020, .093, false);
  }
  box(roof, roofFixtures, windowRailX, windowRailY, windowRail.z, windowRailWidth, .021, .064, false).renderOrder = 6;
  const [rearLampX, rearLampY, rearLampZ] = rearLampMount;
  box(ceiling, cafePlaster, rearLampX, rearLampY + .074, rearLampZ, .56, .047, .090, false);
  const rearRailTop = rearLampY + .072;
  for (const side of [-1, 1]) {
    box(ceiling, cafePlaster, rearLampX + side * .195, (rearRailTop + cafeCeilingY) / 2, rearLampZ,
      .024, cafeCeilingY - rearRailTop, .026, false);
  }

  const ventX = -1.235;
  const ventZ = -1.475;
  const ventHousingTop = 3.606 + .215 / 2;
  box(full, cafePlaster, ventX, (ventHousingTop + ceilingLocalY) / 2, ventZ,
    1.12, ceilingLocalY - ventHousingTop, 1.06, false);
  box(full, cafePlaster, ventX, 3.606, ventZ, 1.51, .215, 1.43, false);
  box(full, cafePlaster, ventX, 3.514, ventZ, 1.47, .072, 1.39, false);
  box(full, cafePlaster, ventX, 3.471, ventZ, 1.375, .033, 1.299, false);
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

  const rearWallZ = backZ - rear.depth + .07;
  const rearPipeRuns = [
    { runX: 4.13, runY: 3.399, x: rear.right - .151, z: rearWallZ + .23, width: .065, y: 2.66 - ceilingFixtureRise },
    { runX: 3.936, runY: 3.400, x: rear.right - .343, z: rearWallZ + .35, width: .053, y: 2.75 - ceilingFixtureRise }
  ];
  const pipes = [
    { width: .072, points: [[-.52, 3.656, -1.51], [-.41, 3.656, -1.51], [-.41, 3.485, -1.51], [3.65, 3.485, -1.51], [3.92, 3.485, -1.24], [4.10, 3.410, -1.24]] },
    { width: .043, points: [[-.53, 3.602, -1.72], [-.58, 3.516, -1.72], [3.60, 3.516, -1.72], [3.97, 3.516, -1.35]] },
    ...rearPipeRuns.map(({ runX, runY, x, z, width, y }) => ({ width, points: [
      [runX, runY, 6.12], [runX, runY, backZ + 1.19], [x, 3.24, backZ + .83],
      [x, 3.24, z], [x, y, z], [x, y, rearWallZ - .025]
    ] }))
  ];
  const pipeMaterial = new THREE.MeshLambertMaterial({ color: cafePlaster });
  for (const { width, points } of pipes) {
    const tube = roundedPipe(points, width);
    addMesh(full, tube, pipeMaterial, 0, 0, 0, false);
    addMesh(roofMarks, tube, roofFixtures, 0, 0, 0, false).renderOrder = 6;
  }
  for (const { runX: x, runY: y, width } of rearPipeRuns) {
    for (const z of [-4.69, -2.96, -.21, 1.55, 2.51]) {
      rod(full, pipeMaterial, [x, y, z - .034], [x, y, z + .034], width + .020, 12, false);
      box(full, cafePlaster, x, (ceilingLocalY + y) / 2, z, .035, ceilingLocalY - y, .036, false);
    }
  }
  for (const x of [.46, 1.86, 3.12]) {
    rod(full, pipeMaterial, [x - .03, 3.485, -1.51], [x + .03, 3.485, -1.51], .090, 12, false);
    box(full, cafePlaster, x, (3.485 + ceilingLocalY) / 2, -1.51, .023, ceilingLocalY - 3.485, .035, false);
  }
  for (const { x, z, width, y } of rearPipeRuns) {
    const wallX = rear.right - .07;
    const braceY = 2.80;
    rod(full, pipeMaterial, [x, braceY - .022, z], [x, braceY + .022, z], width + .013, 12, false);
    box(full, cafePlaster, (x + wallX) / 2, braceY, z, wallX - x + .026, .037, .048, false);
    const hangerZ = backZ - .68;
    rod(full, pipeMaterial, [x, 3.24, hangerZ - .023], [x, 3.24, hangerZ + .023], width + .013, 12, false);
    box(full, cafePlaster, x, (3.24 + ceilingLocalY) / 2, hangerZ, .032, ceilingLocalY - 3.24, .045, false);
    rod(full, pipeMaterial, [x, y, rearWallZ - .009], [x, y, rearWallZ + .029], width + .027, 20, false);
  }

  const plantY = cafeCeilingY - (ceilingRise - ceilingFixtureRise) - .83;
  const hangingPlant = groupAt(ceiling);
  buildCounterHangingPlant(hangingPlant, { x: 3.46, y: plantY, z: -5.61, ceiling: cafeCeilingY, finish: cafePlaster });
  shadeCafePlant(hangingPlant);
  shadeCafeCeilings(ceiling, mainCeiling, rearCeiling);
  batch(ceiling);
  batch(roof);
  return {
    shadowCasters: ceiling,
    setLampAppearance({ groups }, daylight) {
      lensInDaylight.copy(unlit).multiplyScalar(.018 + .982 * daylight * daylight);
      filamentInDaylight.copy(unlitFilament).multiplyScalar(.035 + .965 * daylight);
      for (const [i, { tone, strength, color }] of groups.entries()) {
        const light = Math.min(1, Math.sqrt(strength));
        const bulb = bulbMaterials[i];
        const diffuser = diffusers[i];
        if (diffuser) {
          bulb.color.setRGB(...color, THREE.SRGBColorSpace).lerp(whiteBulb, .48).lerp(lensInDaylight, 1 - light);
          diffuser.color.setRGB(...color, THREE.SRGBColorSpace).lerp(whiteBulb, .20).lerp(lensInDaylight, 1 - light);
        } else {
          bulb.color.copy(warmFilament).lerp(whiteBulb, tone).lerp(filamentInDaylight, 1 - light);
        }
      }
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
  const surfaces = buildCounterShelf(shelf, lower, upper);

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
  for (const surface of surfaces) shadeCafeShelf(surface, [shelf]);
  return { shelf, speaker: speaker.localToWorld(new THREE.Vector3(0, .14, .18)) };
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

function buildBackCounter(parent, backWall) {
  const front = backZ + .78;
  const prep = groupAt(parent, 0, 0, front);
  const left = -3.94;
  const right = 1.42;
  const width = right - left;
  const center = (left + right) / 2;
  const surface = counterTop.level;
  const iceLeft = .095;
  const iceRight = 1.045;
  const iceX = (iceLeft + iceRight) / 2;
  const ovenX = -2.218;
  const ovenY = .156;
  const ovenZ = -.315;
  const fridgeLeft = ovenX + ovenWidth / 2 + .018;
  const fridgeRight = iceLeft - .017;
  const fridgeX = (fridgeLeft + fridgeRight) / 2;
  const tiles = canvasTexture(152, 32, ctx => {
    ctx.fillStyle = '#b2aba0';
    ctx.fillRect(0, 0, 152, 32);
    for (let x = 0; x < 152; x += 8) {
      ctx.fillStyle = ['#e5dfd6', '#e1dbd2', '#e8e2d8'][(x / 8) % 3];
      ctx.fillRect(x, 1, 7, 30);
      ctx.fillStyle = '#f1eae0';
      ctx.fillRect(x, 1, 1, 30);
    }
  });
  plane(backWall, mapped(tiles), center, 1.534, .087, width, .713).receiveShadow = true;

  for (const [a, b] of [[left + .04, fridgeLeft], [iceRight, right - .04]]) {
    offsetMeshDepth(box(prep, '#786854', (a + b) / 2, .088, -.341, b - a, .16, .630), 3);
  }
  for (const [a, b] of [[left, ovenX - ovenWidth / 2], [iceRight, right]]) {
    addCafeCounterPanel(prep, (a + b) / 2, .631, -.358, b - a, 1.010, .664);
  }
  for (const [x, w, n] of [[-3.303, 1.123, 3], [(iceRight + right) / 2, right - iceRight - .026, 1]]) {
    const height = .925 / n;
    for (let i = 0; i < n; i++) {
      const y = .613 + (i - (n - 1) / 2) * height;
      addCafeCounterPanel(prep, x, y, -.016, w, height - .020, .041);
      box(prep, '#76634f', x, y + height / 2 - .083, .016, .232, .030, .039);
      box(prep, '#b4a38b', x, y + height / 2 - .077, .036, .217, .015, .011);
    }
  }
  const fridge = buildCafePrepRefrigerator(prep, fridgeX, .004, -.035, fridgeRight - fridgeLeft);
  const iceMaker = buildCafeIceMaker(groupAt(prep, iceX, .003, -.026), iceRight - iceLeft - .012);
  const scoopIce = { staffX: (iceX + .042) * room.widthScale, staffZ: front + .682, heading: Math.PI };
  const fridgeStaff = { staffZ: front + .785, heading: Math.PI };
  const fetchMilk = { ...fridgeStaff, staffX: (fridgeX - .24) * room.widthScale };
  const fetchAde = { ...fridgeStaff, staffX: (fridgeX + .24) * room.widthScale };
  const oven = buildCafeOven(prep, ovenX, ovenY, ovenZ);
  const ovenStation = {
    ...oven,
    staffX: (ovenX + .09) * room.widthScale,
    landingStaffX: -3.61 * room.widthScale,
    staffZ: front + ovenZ + 1.16,
    heading: Math.PI,
    landing: new THREE.Vector3(-3.73 - ovenX, surface - ovenY + .004, -.16 - ovenZ)
  };
  const topBack = prepTop.back - front;
  const topFront = prepTop.front - front;
  buildCafeCounterSlab(prep, center, surface, (topBack + topFront) / 2, prepTop.right - prepTop.left, topFront - topBack);

  const goods = groupAt(prep);
  worktopMicrowave(goods, -2.276, surface, -.376);
  worktopBlender(goods, -1.371, surface, -.333, '#dfd7c4');
  buildCafePrepDishes(goods, { y: surface, z: -.337 });
  const tubs = new THREE.MeshLambertMaterial({ color: '#b4afa4', transparent: true, opacity: .37, depthWrite: false });
  for (const [column, x] of [-.79, -.51].entries()) for (let i = 0; i < 3; i++) {
    const at = surface + .071 + i * .139;
    roundedBlock(goods, tubs, x, at, -.510, .207, .127, .244, .018, false);
    roundedBlock(goods, i === 1 ? '#ccc4b4' : '#a6a293', x, at + .068, -.510, .221, .017, .252, .012);
    if (column === 0) roundedBlock(goods, '#574434', x, at - .020, -.510, .175, .078, .208, .011);
  }
  for (const [x, z, height] of [[-.99,-.156,3],[-.81,-.150,4],[-.61,-.112,3]]) paperCups(goods, x, surface, z, .077, height, '#e8ddcd');
  box(parent, '#9f9480', -.946, .015, front + .449, 4.41, .019, .488, false).receiveShadow = true;
  for (const z of [front + .224, front + .674]) box(parent, '#827a6c', -.946, .026, z, 4.39, .009, .023, false);
  return { goods, ovenStation, fridge, fetchMilk, fetchAde, iceMaker, scoopIce };
}

function buildRearPrep(parent) {
  const nook = groupAt(parent, (rear.left + rear.right) / 2, 0, backZ - rear.depth);
  const top = 1.012;
  box(nook, '#70665a', 0, .076, .355, 2.098, .132, .562);
  box(nook, '#aa8c69', 0, .550, .362, 2.140, .853, .559);
  const worktop = box(nook, '#d0a877', 0, .977, .366, 2.172, .070, .604);
  for (const x of [-.679, .039, .745]) {
    box(nook, x > .5 ? '#999e92' : '#bd9b74', x, .544, .659, .668, .815, .033);
    box(nook, '#777d72', x, .857, .690, .208, .028, .047);
  }
  for (const y of [.186, .220, .254]) box(nook, '#747c72', .745, y, .681, .469, .016, .013);
  for (const x of [-.996, .680]) {
    for (const z of [.136, .544]) box(nook, '#767970', x, 1.581, z, .043, 1.146, .046);
  }
  const shelves = [1.417, 2.032].map(y => box(nook, '#b68d62', -.158, y, .340, 1.704, .068, .441));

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
  const bagAnchor = groupAt(nook, .529, .009, 1.20, -.13);
  const open = buildCafeBeanSack(bagAnchor, { open: true, scale: .97 });
  buildCafeBeanSack(groupAt(nook, 1.011, .009, .98, .19), { scale: .88 });
  buildCafeBeanSack(groupAt(nook, 1.043, .009, 1.52, -.22), { scale: .75 });
  for (const surface of [worktop, ...shelves]) shadeCafeShelf(surface, [nook]);
  return { nook, beans: { staffX: 2.78 * room.widthScale, staffZ: backZ - .70, heading: Math.PI / 2,
    mouth: open.model.localToWorld(open.mouth).toArray() } };
}

function buildRoastingStation(parent) {
  const bench = groupAt(parent, 3.71, 0, -7.15);
  bench.name = 'cafe-roasting-bench';
  roundedBlock(bench, '#9d744d', 0, .831, .035, 1.00, .070, 1.02, .026);
  const stand = '#3f413e';
  for (const x of [-.43, .43]) for (const z of [-.40, .47]) box(bench, stand, x, .407, z, .058, .804, .058);
  for (const z of [-.40, .47]) box(bench, stand, 0, .252, z, .85, .041, .039);
  const roaster = buildCafeCoffeeRoaster(groupAt(bench, 0, .869, -.045));
  roaster.model.scale.setScalar(.87);
  const anchor = point => roaster.model.localToWorld(point).toArray();
  return { ...roaster, staffX: 3.62 * room.widthScale, staffZ: -6.23, heading: Math.PI,
    hopper: anchor(roaster.hopper), chute: anchor(roaster.chute), cooling: anchor(roaster.cooling) };
}

function countertopDisplay(parent) {
  const surface = 1.183;
  const counterProps = groupAt(parent);
  buildCafeNapkinBox(groupAt(counterProps, -1.924, surface, -4.412, -.07));
  buildCafeStrawHolder(groupAt(counterProps, -2.054, surface, -4.730));

  const bell = groupAt(counterProps, -1.793, surface, -4.876);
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

  const teaJars = [
    { blend: 'mint', x: -.957, z: -4.727, height: .364, yaw: -.14, seed: 619 },
    { blend: 'earlGrey', x: -.613, z: -4.733, height: .350, yaw: .09, seed: 247 },
    { blend: 'hibiscus', x: -.914, z: -4.413, height: .265, yaw: -.07, seed: 583 },
    { blend: 'chamomile', x: -.569, z: -4.437, height: .278, yaw: .17, seed: 911 }
  ];
  for (const { x, z, yaw, ...jar } of teaJars) {
    buildCafeTeaJar(groupAt(counterProps, x, surface, z, yaw), jar);
  }
  tagPropContours(counterProps, { staticModel: true });

  // Keep a pick volume where the clipboard will be after the counter is batched.
  board.updateWorldMatrix(true, false);
  const mesh = new THREE.Mesh(new THREE.BoxGeometry(.602, .717, .084));
  mesh.matrixAutoUpdate = false;
  mesh.matrix.copy(board.matrixWorld).multiply(new THREE.Matrix4().makeTranslation(0, 0, .012));
  mesh.updateMatrixWorld(true);
  return { id, mesh, anchor: board.localToWorld(new THREE.Vector3(0, .17, .047)) };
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

async function buildCounter(parent, backWall) {
  const g = groupAt(parent);
  const { left, split: step, right, front, depth, displayLevel: dessertSurface, level: counterSurface } = counterTop;
  const centerZ = front - depth / 2;
  const lowerBodyTop = dessertSurface - .08;
  const upperBodyTop = counterSurface - .08;
  const width = right - left;
  box(g, ink.woodDark, 0, .072, centerZ, width - .15, .142, depth - .16);
  addCafeCounterPanel(g, 0, (lowerBodyTop + .14) / 2, centerZ, width - .10, lowerBodyTop - .14, depth - .13);
  addCafeCounterPanel(g, (step + right - .05) / 2, (upperBodyTop + lowerBodyTop) / 2, centerZ,
    right - .05 - step, upperBodyTop - lowerBodyTop, depth - .13);
  buildCafeCounterSection(g, left, step, dessertSurface, front, depth);
  buildCafeCounterSection(g, step, right, counterSurface, front, depth);

  const { x: displayX, y: displayY, z: displayZ, width: displayWidth, depth: displayDepth, height: lowerHeight } = dessertDisplay;
  const stack = groupAt(g, displayX, displayY, displayZ);
  const displayFront = front - displayZ;
  const displayBack = -displayDepth / 2 + .015;
  const displayLights = buildDisplayCase(stack, {
    x: 0, y: 0, z: 0, width: displayWidth, depth: displayDepth, height: lowerHeight
  });
  spillDisplayLight(displayLights, {
    width: displayWidth, glassFront: -displayBack,
    counterFront: displayFront, floorY: .005 - dessertSurface
  });
  const bakeryService = buildBakeryDisplay(stack, {
    ...bakeryDisplay, x: bakeryDisplay.x - displayX, y: bakeryDisplay.y - displayY, z: bakeryDisplay.z - displayZ
  });
  await yieldToBrowser();

  const goods = groupAt(g);
  const espresso = groupAt(goods, 1.58, counterSurface, -4.83);
  const service = buildEspressoMachine(espresso);
  for (const [offset, tone, seed] of [[-.50, 'cream', 731], [.034, 'rose', 518]]) {
    const stand = groupAt(goods, espresso.position.x + offset, counterSurface + .002, espresso.position.z + .551, -.045);
    buildCafeCounterPromoPoster(stand, { copy: 'Advertise\nHere', tone, seed });
    tagPropContours(stand, { staticModel: true });
  }
  const equipmentPoint = ({ position }, [x, y, z]) => [(position.x + x) * room.widthScale, position.y + y, position.z + z];
  const grinder = groupAt(goods, 2.88, counterSurface, -5.16);
  const grind = buildCoffeeGrinder(grinder);

  const menuBoard = countertopDisplay(goods);
  buildCounterCorner(goods, counterSurface);
  await yieldToBrowser();
  const { shelf, speaker } = counterShelf(backWall);
  await yieldToBrowser();
  const prep = buildBackCounter(parent, backWall);
  for (const group of [goods, prep.goods]) group.traverse(mesh => {
    if (mesh.isMesh) mesh.layers.enable(counterReflectionLayer);
  });
  await yieldToBrowser();
  const shadows = bakeCounterShadows([goods], [stack], [prep.goods, shelf]);
  await yieldToBrowser();
  const storage = buildRearPrep(parent);
  const roast = buildRoastingStation(parent);
  const back = front - depth;
  const aisle = back - .64;
  const counterX = (espresso.position.x - 2.33) * room.widthScale;
  const pickupX = (bakeryDisplay.x + bakeryService.pastries[0].position.x) * room.widthScale;
  const dessertStaffZ = back - .28;
  const dessertStaffX = (dessertDisplay.x + dessertDisplay.width / 2 + .26) * room.widthScale;
  const dessertPickup = { staffX: dessertStaffX, staffZ: dessertStaffZ,
    heading: Math.atan2(pickupX - dessertStaffX, bakeryDisplay.z + bakeryService.rearZ - dessertStaffZ) };
  const dessertX = .25 * room.widthScale;
  const [machineX, machineY, machineZ] = equipmentPoint(espresso, service.tray);
  const brew = { x: counterX, z: back + .18, y: counterSurface, staffX: counterX - .05,
    staffZ: back - .74, heading: Math.PI / 12 };
  const baristaStation = {
    brew,
    stageMilk: brew,
    stageIceDrink: brew,
    loadIce: brew,
    iceMaker: prep.iceMaker,
    scoopIce: prep.scoopIce,
    fridge: prep.fridge,
    fetchMilk: prep.fetchMilk,
    fetchAde: prep.fetchAde,
    grind: {
      staffX: grinder.position.x * room.widthScale - .10, staffZ: aisle + .30, heading: Math.PI / 12,
      basket: equipmentPoint(grinder, grind.basket), outlet: equipmentPoint(grinder, grind.outlet),
      display: equipmentPoint(grinder, grind.display),
      setBeans: grind.setBeans, model: grinder
    },
    scoopBeans: storage.beans,
    roastBeans: roast,
    refillBeans: { staffX: grinder.position.x * room.widthScale - .10, staffZ: aisle + .40, heading: .12,
      mouth: equipmentPoint(grinder, grind.mouth) },
    storagePath: [{ x: 2.48 * room.widthScale, z: backZ + 1.21 }, { x: 2.48 * room.widthScale, z: backZ - .47 }],
    machine: {
      x: machineX, z: machineZ, y: machineY,
      staffX: machineX - .12, staffZ: aisle + .29, heading: Math.PI / 12,
      outlet: equipmentPoint(espresso, service.outlet), filter: equipmentPoint(espresso, service.filter),
      indicator: equipmentPoint(espresso, service.indicator)
    },
    wipe: { x: counterX + .15, y: counterSurface, z: back + .17, staffX: counterX + .17, staffZ: aisle + .18, heading: 0 },
    loadOven: prep.ovenStation,
    unloadOven: prep.ovenStation,
    bakery: bakeryService,
    serveDessert: dessertPickup,
    tidyDesserts: dessertPickup,
    offerDessert: { x: dessertX, y: counterSurface + .003, z: front - .25,
      staffX: dessertX - .09, staffZ: dessertStaffZ, heading: 0 }
  };
  return { speaker, menuBoard, shadows, baristaStation, displayLights, displayWidth, displayFront, displayBack, rearPrep: storage.nook };
}

function yieldToBrowser() {
  return globalThis.scheduler?.yield?.() ?? new Promise(resolve => setTimeout(resolve, 0));
}

export async function createCafeMap(scene) {
  const interior = groupAt(scene);
  interior.scale.x = room.widthScale;
  const { walls, neutralGlazing } = buildEnvelope(interior);
  await yieldToBrowser();
  const wallDecor = buildWallDecor(walls);
  await yieldToBrowser();
  const ceiling = buildCeiling(interior);
  await yieldToBrowser();
  const furnishings = groupAt(interior);
  const {
    speaker, menuBoard, shadows, baristaStation, displayLights, displayWidth, displayFront, displayBack, rearPrep
  } = await buildCounter(furnishings, walls.back.full);
  interior.cafeCounterShadows = shadows;
  await yieldToBrowser();
  const seats = buildCafeSeating(furnishings).map(seat => ({ ...seat, x: seat.x * room.widthScale }));
  for (const side of ['left', 'right']) {
    await yieldToBrowser();
    const { plants, posters } = wallDecor[side];
    shadeCafeWall(walls[side].sideWall, 'front', cafeRoomInterior, true, { plants, objects: [furnishings, ...posters] });
  }
  const { surfaces, vent } = walls.back.rearSpace;
  for (const { mesh, face, lateral } of surfaces) {
    await yieldToBrowser();
    shadeCafeWall(mesh, face, cafeRearInterior, lateral, { objects: [rearPrep, vent] });
  }
  const { ready: shadowsReady } = await prepareCafeStaticShadows(furnishings, ceiling.shadowCasters, walls, storefrontOpenings, {
    lights: displayLights, width: displayWidth, front: displayFront, back: displayBack
  });
  await yieldToBrowser();
  // Keep the spotlights and the composited shelf wash outside the static mesh batch.
  interior.attach(displayLights);
  // Animation needs the equipment pivots and moving contents after the furniture bake.
  for (const station of [baristaStation.bakery, baristaStation.loadOven, baristaStation.fridge,
    baristaStation.iceMaker, baristaStation.grind, baristaStation.roastBeans]) interior.attach(station.model);
  batch(furnishings, [...seats, menuBoard]);
  for (const { full, cut } of Object.values(walls)) {
    await yieldToBrowser();
    batch(full);
    batch(cut);
  }
  interior.staticDraws = captureStaticDraws([furnishings, ...Object.values(walls).flatMap(({ full, cut }) => [full, cut])]);
  Object.assign(interior, await shadowsReady);
  return {
    root: interior,
    seats,
    speaker,
    baristaStation,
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

export { addMesh, batch, box, buildPlant, canvasTexture, chair, cup, cupHandle, cylinder, displayCake, groupAt, lathe, leafTexture, mapped, plane, randomFrom, rod, tagOutlineMeshes };

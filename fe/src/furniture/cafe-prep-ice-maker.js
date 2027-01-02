import * as THREE from '../vendor/three.module.min.js';
import { addMesh, batch, box, cylinder, groupAt, randomFrom, roundedBlock, roundedShape } from '../scene-mesh.js';
import { buildCafeIceCube } from './cafe-ice-cubes.js';
import { applianceSteel } from './cafe-steel.js';

const back = -.642;
const front = .048;
const lip = .632;
const top = 1.105;
const hinge = -.142;
const rise = 1.070 - lip;
const run = front - hinge;
const doorLength = Math.hypot(rise, run);
const slope = -Math.atan2(run, rise);

function compressorPanel(parent, width, steel) {
  const panel = roundedShape(width - .019, .605, .015);
  const columns = 7, rows = 11;
  const space = (width - .130) / columns;
  const radius = .0065;
  for (let row = 0; row < rows; row++) for (let column = 0; column < columns; column++) {
    const x = (column - (columns - 1) / 2) * space;
    const y = -.237 + row * .028;
    const half = space * .40 - radius;
    const hole = new THREE.Path().moveTo(x - half, y - radius).lineTo(x + half, y - radius);
    hole.absarc(x + half, y, radius, -Math.PI / 2, Math.PI / 2, false);
    hole.lineTo(x - half, y + radius);
    hole.absarc(x - half, y, radius, Math.PI / 2, Math.PI * 1.5, false);
    hole.closePath();
    panel.holes.push(hole);
  }
  const geometry = new THREE.ExtrudeGeometry(panel, { depth: .013, curveSegments: 3, bevelEnabled: false });
  addMesh(parent, geometry, steel, 0, .330, front);
  box(parent, '#25292b', 0, .240, front - .027, width - .074, .445, .021);
}

function iceHatch(parent, width, black, chrome) {
  const pivot = groupAt(parent, 0, lip + rise, hinge);
  pivot.name = 'ice-maker-hinged-hatch';
  const panel = groupAt(pivot);
  panel.rotation.x = slope;
  for (const side of [-1, 1]) {
    box(panel, black, side * (width / 2 - .033), -doorLength / 2, .007, .044, doorLength, .035);
  }
  for (const y of [-.023, -doorLength + .025]) {
    roundedBlock(panel, black, 0, y, .008, width - .019, .053, .039, .009);
  }
  roundedBlock(panel, chrome, 0, -.062, .030, width - .138, .021, .026, .005);
  const window = new THREE.MeshLambertMaterial({ color: '#a9c1c5', transparent: true, depthWrite: false, opacity: .63,
    side: THREE.DoubleSide, userData: { glassFresnel: { base: .10, edge: .49, power: 3.2 }, glassReflection: true } });
  box(panel, window, 0, -doorLength / 2, .004, width - .123, doorLength - .079, .010, false).renderOrder = 4;
  const grip = new THREE.Vector3(0, -.062, .046);
  return { pivot, panel, grip };
}

export function buildCafeIceMaker(parent, width) {
  const model = groupAt(parent);
  model.name = 'cafe-prep-ice-maker';
  const fixed = groupAt(model);
  const steel = applianceSteel('#c9cbcd', .78, .30, 1.23);
  const chrome = applianceSteel('#dfe2e2', .91, .22, 1.36);
  const black = applianceSteel('#32383c', .47, .41, .72);
  const liner = applianceSteel('#9eaaab', .45, .49, .80, '#aad0dd', .064);
  const rubber = '#242829';
  const side = new THREE.Shape().moveTo(-front, .040).lineTo(-front, lip).lineTo(-hinge, top)
    .lineTo(-back, top).lineTo(-back, .040).closePath();
  const panel = new THREE.ExtrudeGeometry(side, { depth: .023, bevelEnabled: true,
    bevelSegments: 2, bevelThickness: .005, bevelSize: .005, curveSegments: 3 }).rotateY(Math.PI / 2);
  for (const x of [-width / 2 + .006, width / 2 - .029]) addMesh(fixed, panel, black, x, 0, 0);
  box(fixed, steel, 0, .565, back + .013, width - .038, 1.040, .026);
  box(fixed, steel, 0, top - .013, (back + hinge) / 2, width, .028, hinge - back);
  box(fixed, black, 0, .065, -.287, width - .040, .060, .602);
  for (const x of [-width / 2 + .073, width / 2 - .073]) for (const z of [back + .076, front - .082]) {
    cylinder(fixed, rubber, x, .023, z, .024, .046, 14);
  }
  compressorPanel(fixed, width, steel);
  roundedBlock(fixed, black, 0, .565, front + .017, .226, .074, .014, .013);
  box(fixed, '#132d36', 0, .565, front + .026, .115, .035, .003, false);
  const led = new THREE.MeshBasicMaterial({ color: '#a8c8c9' });
  for (const x of [-.080, .080]) for (const y of [.552, .580]) box(fixed, chrome, x, y, front + .027, .015, .009, .004, false);
  for (const x of [-.027, -.011, .016]) box(fixed, led, x, .566, front + .029, .009, .012, .002, false);

  box(fixed, liner, 0, .565, -.290, width - .057, .028, .562);
  box(fixed, liner, 0, .818, back + .044, width - .047, .464, .023);
  for (const x of [-(width / 2 - .030), width / 2 - .030]) {
    box(fixed, liner, x, .778, -.353, .013, .401, .495);
  }
  roundedBlock(fixed, black, 0, lip + .006, front - .011, width, .054, .056, .009);
  box(fixed, led, 0, 1.073, hinge - .036, width - .151, .012, .028, false);
  const hatch = iceHatch(model, width, black, chrome);

  const stock = groupAt(fixed);
  const pickup = groupAt(model);
  const random = randomFrom(443);
  let index = 0;
  for (let layer = 0; layer < 4; layer++) {
    for (let row = 0; row < 6; row++) for (let column = 0; column < 10; column++) {
      const x = (column - 4.5) * (width - .110) / 10 + (random() - .5) * .037;
      const z = -.525 + row * .088 + (random() - .5) * .034;
      const pileHeight = 2.14 + 1.22 * (1 - row / 5) - .65 * Math.abs(x) / width + random() * .54;
      if (layer > pileHeight) continue;
      const selected = layer === 2 && row >= 3 && column >= 5 && column <= 7;
      const cube = buildCafeIceCube(selected ? pickup : stock, index++, .063 + random() * .034, true);
      cube.position.set(x, .594 + layer * .066 + (random() - .5) * .027, z);
      cube.rotation.set((random() - .5) * 1.12, random() * Math.PI, (random() - .5) * 1.12);
    }
  }
  batch(fixed);

  return {
    model, hatch: hatch.pivot, panel: hatch.panel, grip: hatch.grip,
    bin: new THREE.Vector3(.097, .738, -.187),
    setOpen(amount, drawn = false) {
      hatch.pivot.rotation.x = -1.12 * amount;
      pickup.visible = !drawn;
      liner.emissiveIntensity = .064 + .19 * amount;
    }
  };
}

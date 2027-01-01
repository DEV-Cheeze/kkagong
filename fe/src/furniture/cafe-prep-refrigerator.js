import * as THREE from '../vendor/three.module.min.js';
import { batch, box, cylinder, groupAt, offsetMeshDepth, rod, roundedBlock } from '../scene-mesh.js';
import { applianceSteel as metal } from './cafe-steel.js';
import { buildCafeFridgeIngredient } from './cafe-fridge-ingredients.js';

const depth = .646;
const height = 1.112;
const headerY = 1.054;
const divider = .048;
const outerWall = .036;
const middleRack = .217;
const upperRack = .578;
const tallStock = middleRack + .008;
const shortStock = upperRack + .008;

function doorAt(model, panel, handle, seal, side, width) {
  const door = groupAt(model, side * (width / 2 - .014), .102, .009);
  door.name = side < 0 ? 'refrigerator-left-door' : 'refrigerator-right-door';
  const leaf = width / 2 - .024;
  const x = -side * leaf / 2;
  roundedBlock(door, panel, x, .441, 0, leaf, .882, .065, .021);
  roundedBlock(door, seal, x, .441, -.037, leaf - .035, .835, .013, .014);
  roundedBlock(door, panel, x, .441, -.055, leaf - .063, .783, .028, .017);
  const gripX = -side * (leaf - .086);
  for (const y of [.576, .773]) roundedBlock(door, panel, gripX, y, .050, .052, .042, .050, .009);
  roundedBlock(door, handle, gripX, .675, .078, .032, .229, .032, .011);
  return { door, grip: new THREE.Vector3(gripX, .675, .090) };
}

function shelves(chamber, wire, lining, center, width) {
  for (const y of [middleRack, upperRack, .853]) {
    for (const x of [-1, 1]) box(chamber, lining, center + x * (width / 2 - .019), y, -.306,
      .029, .022, .526, false);
    for (const z of [-.072, -.547]) rod(chamber, wire, [center-width/2+.027,y,z], [center+width/2-.027,y,z], .006, 7);
    for (let bar = 0; bar < 14; bar++) {
      const x = center + (bar / 13 - .5) * (width - .066);
      rod(chamber, wire, [x,y,-.072], [x,y,-.547], .0035, 6, false);
    }
  }
  box(chamber, wire, center, .878, -.595, .172, .107, .018, false);
  for (let slot = 0; slot < 5; slot++) box(chamber, '#777f80', center, .841 + slot * .017, -.583, .122, .005, .005, false);
}

export function buildCafePrepRefrigerator(parent, x, y, z, width) {
  const model = groupAt(parent, x, y, z);
  model.name = 'cafe-prep-refrigerator';
  const fixed = groupAt(model);
  const body = metal('#b9bcbe', .72, .38, .99);
  const brushed = metal('#c9cbcd', .78, .30, 1.23);
  const polished = metal('#dfe2e2', .91, .22, 1.36);
  const seal = metal('#777f81', .23, .72, .50);
  const lining = metal('#b9c1c3', .46, .50, .82, '#b6d1e0', .015);
  const wire = metal('#cdd1d0', .75, .33, 1.06, '#acccd7', .012);
  const strip = new THREE.MeshBasicMaterial({ color: '#c6d6d9' });
  const control = new THREE.MeshLambertMaterial({ color: '#6f7d82' });
  for (const side of [-1, 1]) box(fixed, body, side * (width / 2 - outerWall / 2), height / 2 + .016, -depth / 2,
    outerWall, height - .030, depth);
  box(fixed, body, 0, height / 2 + .017, -depth + .016, width - .056, height - .046, .032);
  for (const level of [.088, 1.078]) {
    offsetMeshDepth(box(fixed, body, 0, level, -depth / 2, width - .052, .078, depth), -3);
  }
  box(fixed, lining, 0, .555, -depth * .475, divider, .886, depth * .95);
  offsetMeshDepth(roundedBlock(fixed, brushed, 0, headerY, -.004, width, .111, .094, .018), -3);
  roundedBlock(fixed, seal, 0, .064, -.005, width - .043, .035, .043, .007);
  for (const side of [-1, 1]) for (const back of [-.563, -.073]) {
    cylinder(fixed, seal, side * (width / 2 - .099), .028, back, .031, .053, 16);
  }

  const bay = width / 2 - outerWall - divider / 2;
  const center = divider / 2 + bay / 2;
  for (const side of [-1, 1]) {
    const mid = side * center;
    box(fixed, lining, mid, .554, -.607, bay, .879, .039);
    box(fixed, lining, mid, .126, -.302, bay, .017, .568);
    shelves(fixed, wire, lining, mid, bay);
    box(fixed, control, mid, headerY + .004, .044, .073, .024, .003, false);
    for (const dx of [-.022, .003]) box(fixed, strip, mid + dx, headerY + .004, .046, .013, .009, .001, false);
    cylinder(fixed, polished, mid + .086, headerY + .004, .046, .013, .005, 12, .013, false).rotation.x = Math.PI / 2;
    box(fixed, strip, mid, .991, -.068, bay - .139, .012, .032, false);
  }

  const items = {
    milk: buildCafeFridgeIngredient(model, 'milk', -.43, tallStock, -.172),
    syrup: buildCafeFridgeIngredient(model, 'syrup', .290, shortStock, -.166),
    soda: buildCafeFridgeIngredient(model, 'soda', .570, tallStock, -.169)
  };
  for (const [kind, xx, yy, zz] of [
    ['milk', -.56, tallStock, -.411], ['milk', -.30, tallStock, -.394], ['milk', -.24, tallStock, -.177],
    ['syrup', .52, shortStock, -.387], ['syrup', .30, shortStock, -.406],
    ['soda', .52, tallStock, -.435], ['soda', .33, tallStock, -.480]
  ]) {
    const extra = buildCafeFridgeIngredient(fixed, kind, xx, yy, zz);
    extra.model.rotation.y = (xx + zz) * .35;
  }
  batch(fixed);

  const left = doorAt(model, brushed, polished, seal, -1, width);
  const right = doorAt(model, brushed, polished, seal, 1, width);
  const doors = [left.door, right.door];
  function setOpen(bayName, amount) {
    left.door.rotation.y = bayName === 'milk' ? -1.25 * amount : 0;
    right.door.rotation.y = bayName === 'ade' ? 1.25 * amount : 0;
    lining.emissiveIntensity = .015 + amount * .19;
    wire.emissiveIntensity = .012 + amount * .12;
  }

  return { model, doors, items, setOpen, handles: { milk: left, ade: right } };
}

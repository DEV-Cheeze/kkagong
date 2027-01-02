import * as THREE from '../vendor/three.module.min.js';
import { cylinder, groupAt, lathe, rod } from '../scene-mesh.js';

const glass = new THREE.MeshLambertMaterial({
  color: '#ffe9c7', transparent: true, opacity: .77, depthWrite: false,
  userData: { glassFresnel: { base: .12, edge: .84, power: 2.35 }, glassReflection: true }
});
const pointedGlass = new THREE.MeshLambertMaterial({
  color: '#fff0de', transparent: true, opacity: .82, depthWrite: false,
  userData: { glassFresnel: { base: .09, edge: .95, power: 1.48 }, glassReflection: true }
});
const socketRing = '#cfc5b3';

function buildPointedShade(light, finish, filament) {
  cylinder(light, finish, 0, .206, 0, .043, .094, 24, .050, false);
  cylinder(light, '#a87c52', 0, .154, 0, .053, .022, 24, .053, false);
  cylinder(light, '#eabf88', 0, .137, 0, .046, .015, 24, .046, false);
  lathe(light, pointedGlass, [
    [0, -.267], [.006, -.261], [.031, -.217], [.103, -.120], [.167, -.019],
    [.177, .014], [.174, .033], [.159, .051], [.091, .103], [.043, .133]
  ], 0, 0, 0, 12, false).renderOrder = 3;

  rod(light, '#ad8058', [0, .126, 0], [0, -.126, 0], .007, 8, false);
  for (let index = 0; index < 5; index++) {
    const angle = .38 + index * Math.PI * 2 / 5;
    const x = Math.cos(angle);
    const z = Math.sin(angle);
    rod(light, '#ad8058', [0, .108, 0], [x * .055, .058, z * .055], .003, 6, false);
    rod(light, filament, [x * .056, .067, z * .056], [x * .062, .013, z * .062], .010, 8, false);
    rod(light, filament, [x * .043, -.067, z * .043], [x * .033, -.122, z * .033], .007, 8, false);
  }
}

export function buildCounterPendant(parent, { mount, source, pendant }, finish, filament) {
  const [x, y, z] = source;
  const light = groupAt(parent, x, y, z);
  const drop = pendant === 'drop';
  light.name = drop ? 'counter-drop-pendant' : 'counter-globe-pendant';
  const canopy = mount[1] - y;
  cylinder(light, finish, 0, canopy - .021, 0, .060, .041, 24, .055, false);
  rod(light, finish, [0, drop ? .245 : .201, 0], [0, canopy - .037, 0], .008, 10, false);
  if (drop) {
    buildPointedShade(light, finish, filament);
    return;
  }
  cylinder(light, finish, 0, .157, 0, .053, .115, 28, .049, false);
  cylinder(light, socketRing, 0, .103, 0, .055, .020, 28, .053, false);

  const envelope = [
    [0, -.194], [.065, -.181], [.124, -.146], [.171, -.087], [.186, -.009],
    [.169, .057], [.128, .109], [.066, .134], [.047, .126]
  ];
  lathe(light, glass, envelope, 0, 0, 0, 36, false).renderOrder = 3;
  rod(light, '#7d6a51', [-.019, .102, 0], [-.028, -.067, 0], .004, 7, false);
  rod(light, '#7d6a51', [.019, .102, 0], [.028, -.067, 0], .004, 7, false);
  for (const [a, b] of [
    [[-.028, -.067, 0], [-.016, .045, 0]],
    [[-.016, .045, 0], [0, -.050, 0]],
    [[0, -.050, 0], [.016, .045, 0]],
    [[.016, .045, 0], [.028, -.067, 0]]
  ]) rod(light, filament, a, b, .005, 6, false);
}

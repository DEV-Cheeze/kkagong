import * as THREE from '../vendor/three.module.min.js';
import { addMesh, groupAt, lathe, randomFrom } from '../scene-mesh.js';
import { steelEnvironment } from './cafe-steel.js';

const strawShape = new THREE.LatheGeometry([
  [1, 0], [1, .994], [.97, 1], [.74, 1], [.70, .991], [.70, .88], [0, .88]
].map(([r, y]) => new THREE.Vector2(r, y)), 12);
const up = new THREE.Vector3(0, 1, 0);

export function buildCafeStrawHolder(parent) {
  const model = groupAt(parent);
  model.name = 'cafe-counter-straw-holder';
  const envMap = steelEnvironment();
  const powderCoat = new THREE.MeshPhysicalMaterial({
    color: '#23313b', metalness: .28, roughness: .41, clearcoat: .14,
    clearcoatRoughness: .43, envMap, envMapIntensity: .53,
    userData: { smoothLighting: true, counterShadow: true }
  });
  const rubber = new THREE.MeshStandardMaterial({ color: '#181d21', roughness: .9 });
  const straws = [['#24282b', .35], ['#2d3032', .43], ['#383a39', .52]].map(([color, roughness]) =>
    new THREE.MeshPhysicalMaterial({ color, roughness, metalness: 0, clearcoat: .27,
      clearcoatRoughness: .35, envMap, envMapIntensity: .48,
      userData: { smoothLighting: true, counterShadow: true } }));

  lathe(model, powderCoat, [
    [0, .008], [.079, .008], [.087, .015], [.091, .034], [.103, .180], [.104, .191],
    [.105, .200], [.100, .205], [.092, .204], [.090, .199], [.094, .191],
    [.091, .176], [.077, .031], [0, .025]
  ], 0, 0, 0, 40);
  lathe(model, rubber, [[0, .002], [.078, .002], [.084, .007], [.080, .015]], 0, 0, 0, 32);

  const random = randomFrom(8145);
  const direction = new THREE.Vector3();
  const base = new THREE.Vector2();
  for (const [row, z] of [-.044, -.015, .016, .045].entries()) for (const x of [-.048, -.016, .016, .048]) {
    const stagger = row % 2 === 0 ? -.007 : .008;
    base.set(x + stagger + (random() - .5) * .012, z + (random() - .5) * .009).clampLength(0, .060);
    const rise = .36 + .113 * random() - .35 * z;
    const radius = .0057 + .0022 * random();
    direction.set(x * .88 + (random() - .5) * .018, rise, z * .88 + (random() - .5) * .020);
    const straw = addMesh(model, strawShape, straws[Math.floor(random() * straws.length)], base.x, .030, base.y);
    straw.scale.set(radius, direction.length(), radius);
    straw.quaternion.setFromUnitVectors(up, direction.normalize());
  }
}

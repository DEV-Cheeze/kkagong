import * as THREE from '../vendor/three.module.min.js';
import { addMesh, cylinder, groupAt, rod } from '../scene-mesh.js';

export function cactus(parent, x, y, z, scale) {
  const plant = groupAt(parent, x, y, z);
  plant.scale.setScalar(scale);
  cylinder(plant, '#a28657', 0, .105, 0, .136, .210, 9, .094);
  cylinder(plant, '#bfa678', 0, .198, 0, .145, .043, 9, .135);
  cylinder(plant, '#61533a', 0, .220, 0, .124, .010, 9);
  for (const [dx, dz, h, color, lean] of [
    [0, -.018, .282, '#6a8c55', -.05],
    [-.064, .032, .160, '#83a162', .34],
    [.067, .024, .208, '#56774e', -.30]
  ]) {
    const stem = addMesh(plant, new THREE.CapsuleGeometry(.047, h - .094, 4, 7), color, dx, .212 + h / 2, dz);
    stem.rotation.z = lean;
    rod(plant, '#9eae73', [dx + .012, .236, dz + .042], [dx + .012 - lean * h * .55, .199 + h, dz + .038], .008, 5, false);
  }
}

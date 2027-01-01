import * as THREE from '../../vendor/three.module.min.js';
import { lathe } from '../../scene-mesh.js';

const clear = { transparent: true, depthWrite: false };
const glass = new THREE.MeshLambertMaterial({ ...clear, color: '#e4f5f2', opacity: .79 });
glass.userData.glassFresnel = { base: .11, edge: .58, power: 4 };
const rim = new THREE.MeshLambertMaterial({ ...clear, color: '#e4f7f8', opacity: .58 });

export function dessertGlass(parent, foot, mouth, height) {
  lathe(parent, glass, [
    [foot * .92, .009], [foot, .017], [foot * 1.01, .031],
    [mouth * .98, height - .021], [mouth, height - .006], [mouth * .96, height]
  ], 0, 0, 0, 28, false).renderOrder = 1;
  lathe(parent, rim, [
    [0, .004], [foot * .85, .004], [foot * .97, .010], [foot, .015]
  ], 0, 0, 0, 28, false).renderOrder = 1;
  for (const [radius, y] of [[foot, .009], [mouth, height - .003]]) {
    lathe(parent, rim, [
      [radius - .003, y - .004], [radius, y - .002], [radius + .001, y + .002], [radius - .003, y + .004]
    ], 0, 0, 0, 28, false).renderOrder = 1;
  }
}

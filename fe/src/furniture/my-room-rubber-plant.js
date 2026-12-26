import * as THREE from '../vendor/three.module.min.js';
import { addMesh, cylinder, rod } from '../scene-mesh.js';

export function buildRubberPlant(plant) {
  cylinder(plant, '#695850', 0, .182, 0, .314, .363, 12, .235);
  cylinder(plant, '#817263', 0, .334, 0, .324, .072, 12, .301);
  cylinder(plant, '#4e4236', 0, .374, 0, .291, .013, 12);
  const leafGeometry = new THREE.BufferGeometry();
  leafGeometry.setAttribute('position', new THREE.Float32BufferAttribute([
    0, 0, 0, -.194, -.032, .23, 0, .075, .252, .200, -.027, .228,
    -.150, -.086, .413, 0, -.023, .427, .149, -.072, .417, .013, -.15, .56
  ], 3));
  leafGeometry.setIndex([0, 1, 2, 0, 2, 3, 1, 4, 2, 2, 4, 5, 2, 5, 6, 2, 6, 3, 4, 7, 5, 5, 7, 6]);
  leafGeometry.computeVertexNormals();
  const greens = ['#4f815f', '#60966f', '#6b9d66', '#417359'].map(color =>
    new THREE.MeshLambertMaterial({ color, side: THREE.DoubleSide, flatShading: true }));
  for (let i = 0; i < 9; i++) {
    const azimuth = i * 2.399 + .35;
    const y = .56 + (i % 5) * .108;
    const reach = .20 + .075 * (i % 3);
    const x = Math.sin(azimuth) * reach;
    const z = Math.cos(azimuth) * reach;
    rod(plant, '#4d6e4d', [0, .359, 0], [x, y, z], .015, 6);
    const leaf = addMesh(plant, leafGeometry, greens[i % greens.length], x, y, z);
    leaf.rotation.set(-.19 + .129 * (i % 4), azimuth, .063 * (i % 3 - 1), 'YXZ');
    leaf.scale.setScalar(.77 + .095 * (i % 4));
  }
}

import * as THREE from '../vendor/three.module.min.js';
import { addMesh } from '../scene-mesh.js';

const strawFinish = new THREE.MeshStandardMaterial({ color: '#16171a', roughness: .37 });
const up = new THREE.Vector3(0, 1, 0);

export function createDrinkStraw(start, tip) {
  const axis = new THREE.Vector3(...tip).sub(new THREE.Vector3(...start));
  const length = axis.length();
  const angle = new THREE.Quaternion().setFromUnitVectors(up, axis.normalize());
  const geometry = new THREE.LatheGeometry([
    [0, 0], [.0058, 0], [.0058, length - .0008], [.0054, length],
    [.0042, length], [.0039, length - .012], [0, length - .012]
  ].map(([r, y]) => new THREE.Vector2(r, y)), 16);

  return parent => {
    const straw = addMesh(parent, geometry, strawFinish, ...start, false);
    straw.quaternion.copy(angle);
    return straw;
  };
}

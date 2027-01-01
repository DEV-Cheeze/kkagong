import * as THREE from '../../vendor/three.module.min.js';
import { addMesh } from '../../scene-mesh.js';

const sphere = new THREE.SphereGeometry(1, 18, 12);
const enamel = ['#b82b29', '#83a341', '#e8b346', '#643824', '#372625'].map(color =>
  new THREE.MeshLambertMaterial({ color })
);

export function buildDisplayBear(parent, green = false) {
  const [red, lime, gold, nose, dark] = enamel;
  const surface = green ? lime : red;
  addMesh(parent, sphere, surface, 0, .076, 0).scale.set(.061, .069, .045);
  addMesh(parent, sphere, surface, 0, .167, .005).scale.set(.058, .052, .044);
  for (const side of [-1, 1]) {
    addMesh(parent, sphere, surface, side * .047, .203, .002).scale.setScalar(.024);
    addMesh(parent, sphere, gold, side * .047, .205, .017).scale.set(.016, .016, .008);
    const arm = addMesh(parent, sphere, surface, side * .061, .077, .014);
    arm.scale.set(.042, .022, .024);
    arm.rotation.z = side * -.57;
    addMesh(parent, sphere, surface, side * .036, .026, .026).scale.set(.035, .025, .035);
    addMesh(parent, sphere, dark, side * .021, .176, .047).scale.set(.006, .007, .004);
  }
  addMesh(parent, sphere, gold, 0, .153, .042).scale.set(.030, .020, .013);
  addMesh(parent, sphere, nose, 0, .159, .055).scale.set(.010, .006, .004);
  addMesh(parent, sphere, gold, 0, .080, .042).scale.set(.026, .030, .008);
}

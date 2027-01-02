import * as THREE from '../vendor/three.module.min.js';
import { addMesh, cylinder, rod, roundedBlock } from '../scene-mesh.js';

export function buildTaskChair(chair) {
  for (let i = 0; i < 5; i++) {
    const angle = .38 + i * (Math.PI * 2 / 5);
    const x = Math.sin(angle) * .414, z = Math.cos(angle) * .414;
    rod(chair, '#8e9998', [0, .164, 0], [x, .095, z], .034, 7);
    const caster = cylinder(chair, '#4f6065', x, .061, z, .056, .054, 10);
    caster.rotation.set(0, angle, Math.PI / 2, 'YXZ');
  }
  cylinder(chair, '#788688', 0, .287, 0, .064, .337, 10);
  cylinder(chair, '#b2bbad', 0, .405, 0, .043, .187, 10);
  roundedBlock(chair, '#dca63d', 0, .548, 0, .719, .093, .642, .148);
  roundedBlock(chair, '#e6b84e', 0, .582, .024, .693, .055, .570, .151);
  const profile = new THREE.Shape();
  profile.moveTo(-.298, 0);
  profile.quadraticCurveTo(-.365, .224, -.290, .468);
  profile.quadraticCurveTo(-.268, .641, -.185, .773);
  profile.quadraticCurveTo(0, .845, .185, .773);
  profile.quadraticCurveTo(.268, .641, .290, .468);
  profile.quadraticCurveTo(.365, .224, .298, 0);
  profile.quadraticCurveTo(0, -.042, -.298, 0);
  const shell = new THREE.ExtrudeGeometry(profile, {
    depth: .033, bevelSegments: 2, bevelSize: .015, bevelThickness: .012, curveSegments: 6
  });
  const { position } = shell.attributes;
  for (let i = 0; i < position.count; i++) {
    const x = position.getX(i), y = position.getY(i), z = position.getZ(i);
    position.setZ(i, z + .40 * x ** 2 + .108 * Math.sin(y * 3.2));
  }
  shell.computeVertexNormals();
  const back = addMesh(chair, shell, '#d7a541', 0, .568, -.258);
  back.rotation.x = -.29;
}

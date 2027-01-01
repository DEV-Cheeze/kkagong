import * as THREE from '../../vendor/three.module.min.js';
import { addMesh, roundedBlock } from '../../scene-mesh.js';

const sphere = new THREE.SphereGeometry(1, 14, 10);
const skins = ['#333954', '#464967', '#516480'].map(color => new THREE.MeshLambertMaterial({ color }));

export function buildBlueberryTray(parent) {
  roundedBlock(parent, '#d2d4c5', 0, .012, 0, .222, .023, .137, .015);
  for (const [i, [x, y, z, r]] of [
    [-.072, .045, .011, .031], [-.019, .047, .041, .032], [.045, .047, .042, .031],
    [.079, .047, -.010, .033], [-.074, .049, -.032, .035], [-.008, .050, -.026, .036],
    [.044, .054, -.027, .036], [-.042, .092, -.004, .035], [.026, .092, .012, .033],
    [.064, .088, -.015, .028]
  ].entries()) {
    addMesh(parent, sphere, skins[i % skins.length], x, y, z).scale.set(r, r * .93, r);
  }
}

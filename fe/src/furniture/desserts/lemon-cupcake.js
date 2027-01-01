import * as THREE from '../../vendor/three.module.min.js';
import { addMesh } from '../../scene-mesh.js';
import { bakedCrust, loafShape } from '../bakery/pastry-mesh.js';

const paper = new THREE.MeshLambertMaterial({ color: '#b18854' });
const cream = new THREE.MeshLambertMaterial({ color: '#f3d481', emissive: '#f4dda0', emissiveIntensity: .035 });
const piping = new THREE.MeshLambertMaterial({ color: '#fff0b7' });
const outline = angle => [Math.cos(angle), Math.sin(angle)];
const liner = loafShape([
  [.053, 0, .053], [.064, .013, .064], [.076, .076, .076], [.079, .086, .079]
], angle => {
  const pleat = .94 + .07 * Math.cos(angle * 18);
  return [pleat * Math.cos(angle), pleat * Math.sin(angle)];
}, 72);
const cake = loafShape([
  [.063, .070, .063], [.082, .086, .079], [.093, .105, .087], [.080, .135, .076], [.050, .157, .047],
  [.016, .165, .019]
], outline);
const frosting = loafShape([
  [.059, .135, .057], [.071, .151, .066], [.063, .176, .057], [.047, .197, .046],
  [.029, .214, .028], [.014, .229, .014], [.004, .231, .004]
], (angle, height) => {
  const wave = .93 + .09 * Math.cos(7 * angle - height * 13);
  return [Math.cos(angle) * wave, Math.sin(angle) * wave];
});
const zest = loafShape([[.014, 0, .010], [.015, .007, .011], [.004, .013, .004]], outline, 16);
let crust;

export function buildLemonCupcake(parent) {
  crust ??= bakedCrust('#d9a651', '#9d672e', '#f2d08b', 82);
  addMesh(parent, liner, paper, 0, 0, 0);
  addMesh(parent, cake, crust, 0, 0, 0);
  addMesh(parent, frosting, cream, 0, 0, 0);
  addMesh(parent, zest, piping, .022, .196, .027).rotation.y = .60;
}

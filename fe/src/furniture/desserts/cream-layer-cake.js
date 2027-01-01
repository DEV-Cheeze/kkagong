import * as THREE from '../../vendor/three.module.min.js';
import { addMesh, groupAt, roundedBlock } from '../../scene-mesh.js';
import { bakedCrust, loafShape } from '../bakery/pastry-mesh.js';

const icing = new THREE.MeshLambertMaterial({ color: '#f2ead2', emissive: '#e4e8cb', emissiveIntensity: .04 });
const cream = new THREE.MeshLambertMaterial({ color: '#fbf7eb' });
const crumb = new THREE.MeshLambertMaterial({ color: '#d1ab64' });
const rosette = loafShape([
  [.018, 0, .018], [.027, .010, .027], [.022, .021, .022], [.013, .032, .013], [.004, .036, .004]
], (angle, height) => {
  const ripple = 1 + .11 * Math.cos(7 * angle - height * 8);
  return [Math.cos(angle) * ripple, Math.sin(angle) * ripple];
}, 32);
let sponge;

export function buildCreamLayerCake(parent) {
  sponge ??= bakedCrust('#c99a5e', '#a97544', '#edc997', 66);
  const slice = groupAt(parent, 0, 0, 0, -.10);
  for (const [y, height, width, depth, material] of [
    [.025, .050, .177, .150, sponge],
    [.058, .022, .181, .153, icing],
    [.095, .055, .178, .149, sponge],
    [.139, .038, .186, .156, icing],
    [.168, .022, .190, .159, cream]
  ]) {
    roundedBlock(slice, material, 0, y, 0, width, height, depth, .013);
  }
  addMesh(slice, rosette, cream, -.037, .176, -.026);
  addMesh(slice, rosette, cream, .029, .176, -.021);
  roundedBlock(slice, crumb, .031, .202, -.029, .026, .014, .019, .005);
}

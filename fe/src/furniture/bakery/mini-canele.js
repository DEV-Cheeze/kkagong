import { addMesh } from '../../scene-mesh.js';
import { bakedCrust, loafShape } from './pastry-mesh.js';

const flutedCrust = loafShape([
  [.036, 0, .036], [.046, .008, .046], [.050, .021, .050], [.050, .063, .050],
  [.054, .088, .054], [.051, .104, .051], [.039, .109, .039], [.020, .104, .020]
], angle => {
  const fluted = .93 + .12 * Math.cos(10 * angle);
  return [fluted * Math.cos(angle), fluted * Math.sin(angle)];
}, 80);
let crust;

export function buildMiniCanele(parent) {
  crust ??= bakedCrust('#51351f', '#2d1c14', '#945c30', 93);
  addMesh(parent, flutedCrust, crust, 0, 0, 0);
}

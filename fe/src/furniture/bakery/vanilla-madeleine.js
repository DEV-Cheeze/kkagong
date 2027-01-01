import { addMesh } from '../../scene-mesh.js';
import { bakedCrust, madeleineShape } from './pastry-mesh.js';

const shell = madeleineShape(1, .32);
let crust;

export function buildVanillaMadeleine(parent) {
  crust ??= bakedCrust('#bb894e', '#85502e', '#ecd193', 17);
  addMesh(parent, shell, crust, 0, 0, 0);
}

import { addMesh } from '../../scene-mesh.js';
import { bakedCrust, financierShape } from './pastry-mesh.js';

const loaf = financierShape();
let crust;

export function buildClassicFinancier(parent) {
  crust ??= bakedCrust('#9d552d', '#60391f', '#d69050', 87);
  addMesh(parent, loaf, crust, 0, 0, 0);
}

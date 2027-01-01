import { addMesh } from '../../scene-mesh.js';
import { bakedCrust, financierShape, loafShape } from './pastry-mesh.js';

const loaf = financierShape();
const almond = loafShape([
  [.018, 0, .026], [.024, .003, .030], [.018, .009, .026], [.009, .012, .016]
], angle => [Math.cos(angle), Math.sin(angle)], 20);
let crust;
let garnish;

export function buildEarlGreyFinancier(parent) {
  crust ??= bakedCrust('#754a32', '#483021', '#b3865b', 13);
  garnish ??= bakedCrust('#e3bc80', '#b17f46', '#f5dea6', 43);
  addMesh(parent, loaf, crust, 0, 0, 0);
  addMesh(parent, almond, garnish, -.012, .098, .021).rotation.y = .74;
}

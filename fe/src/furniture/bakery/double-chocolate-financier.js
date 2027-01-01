import { addMesh } from '../../scene-mesh.js';
import { bakedCrust, financierShape, loafShape } from './pastry-mesh.js';

const loaf = financierShape();
const chocolateChunk = loafShape([
  [.011, 0, .010], [.015, .005, .014], [.012, .011, .012], [.008, .016, .008]
], angle => [Math.cos(angle), Math.sin(angle)], 9);
let crust;
let chocolate;

export function buildDoubleChocolateFinancier(parent) {
  crust ??= bakedCrust('#623929', '#38231e', '#a26346', 52);
  chocolate ??= bakedCrust('#442820', '#281a19', '#785044', 71);
  addMesh(parent, loaf, crust, 0, 0, 0);
  for (const [x, y, z] of [[-.030, .092, .035], [.021, .098, -.028], [.032, .094, .038], [-.018, .094, -.062]]) {
    addMesh(parent, chocolateChunk, chocolate, x, y, z);
  }
}

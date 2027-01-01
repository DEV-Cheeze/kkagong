import { addMesh } from '../../scene-mesh.js';
import { bakedCrust, loafShape, madeleineShape } from './pastry-mesh.js';

const shell = madeleineShape(1.09, 1.8);
const icing = loafShape([
  [.047, .098, .058], [.060, .112, .067], [.049, .127, .059],
  [.035, .139, .043], [.019, .145, .022], [.009, .146, .009]
], angle => {
  const ripple = 1 + .14 * Math.sin(5 * angle) + .10 * Math.sin(9 * angle + .6);
  return [Math.cos(angle) * ripple, Math.sin(angle) * ripple];
});
let crust;
let glaze;

export function buildLemonMadeleine(parent) {
  crust ??= bakedCrust('#bd873f', '#885028', '#e9b96d', 26);
  glaze ??= bakedCrust('#ead3a1', '#c6965f', '#fff2cd', 42);
  addMesh(parent, shell, crust, 0, 0, 0);
  addMesh(parent, icing, glaze, .005, 0, -.009);
}

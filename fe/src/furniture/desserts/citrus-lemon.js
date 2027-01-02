import { addMesh } from '../../scene-mesh.js';
import { loafShape } from '../bakery/pastry-mesh.js';
import { citrusRind } from './citrus-rind.js';

const fruit = loafShape([
  [.007, 0, .007], [.019, .009, .018], [.041, .021, .039], [.057, .045, .053],
  [.062, .074, .057], [.060, .104, .056], [.047, .126, .044], [.025, .145, .024],
  [.010, .152, .010], [.003, .157, .003]
], angle => [Math.cos(angle), Math.sin(angle)], 32).translate(0, -.077, 0).rotateZ(Math.PI / 2);
let rind;

export function buildDisplayLemon(parent) {
  rind ??= citrusRind('#e0c23d', '#b49a30', '#f0d85e', 41);
  addMesh(parent, fruit, rind, 0, .062, 0);
}

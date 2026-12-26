import { box, rod } from '../scene-mesh.js';
import { ink } from '../cafe-materials.js';

export function buildRectangularTable(g, width, depth, topY, topThickness) {
  for (const signX of [-1, 1]) for (const signZ of [-1, 1]) {
    const endX = signX * (width / 2 - .109);
    const endZ = signZ * (depth / 2 - .139);
    rod(g, ink.metal, [endX * 1.09, .025, endZ * 1.06], [endX, .88, endZ], .038);
    rod(g, ink.metalLight, [endX * 1.09 + .018, .045, endZ * 1.06], [endX + .017, .85, endZ], .014);
  }
  box(g, ink.tableRim, 0, .876, 0, width, .063, depth);
  box(g, ink.tableEdge, 0, .918, 0, width + .026, .041, depth + .021);
  box(g, ink.white, 0, topY, 0, width - .012, topThickness, depth - .014);
}

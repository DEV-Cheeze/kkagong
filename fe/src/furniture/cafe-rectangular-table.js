import { rod, roundedBlock } from '../scene-mesh.js';
import { tableSteel, tableSurface } from './cafe-steel.js';

export function buildRectangularTable(g, width, depth, topY, topThickness) {
  const { support } = tableSteel();
  const surfaceY = topY + topThickness / 2;
  const slabThickness = .036;
  const legTop = surfaceY - slabThickness + .004;
  const extension = (legTop - .88) / (.88 - .025);
  for (const signX of [-1, 1]) for (const signZ of [-1, 1]) {
    const endX = signX * (width / 2 - .109);
    const endZ = signZ * (depth / 2 - .139);
    rod(g, support, [endX * 1.09, .025, endZ * 1.06],
      [endX * (1 - .09 * extension), legTop, endZ * (1 - .06 * extension)], .038, 28);
  }
  // The old edge set the outside dimensions. Keep that footprint with a single slab.
  roundedBlock(g, tableSurface, 0, surfaceY - slabThickness / 2, 0, width + .026, slabThickness, depth + .021, .010);
}

import { box, groupAt, roundedBlock } from '../scene-mesh.js';

const walnut = '#654033';
const woodFace = '#936048';
const bevelLight = '#ac7754';

export function shelfPlank(parent, x, y, width, depth) {
  const shelf = groupAt(parent, x, y, .102);
  roundedBlock(shelf, walnut, 0, -.046, depth / 2, width, .090, depth, .038);
  roundedBlock(shelf, woodFace, 0, .027, depth / 2, width + .072, .061, depth + .06, .044);
  box(shelf, bevelLight, 0, .040, depth + .035, width - .016, .019, .012, false);
  return shelf;
}

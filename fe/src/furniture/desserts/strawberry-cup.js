import { groupAt } from '../../scene-mesh.js';
import { dessertGlass } from './dessert-glass.js';
import { buildStrawberry } from './strawberry.js';

export function buildStrawberryCup(parent, offset = 0) {
  dessertGlass(parent, .058, .071, .171);
  for (const [index, [x, y, z, pitch]] of [
    [-.027, .014, .025, .42], [.025, .015, .024, -.29], [.004, .015, -.026, .52],
    [-.029, .053, .021, .32], [.024, .059, .027, -.40], [-.010, .059, -.031, .40],
    [-.029, .100, .018, -.40], [.023, .104, .015, .46], [.014, .100, -.033, -.58],
    [-.024, .134, .021, -.25], [.027, .137, .009, .61], [-.010, .133, -.025, .40]
  ].entries()) {
    const berry = groupAt(parent, x, y, z, index + offset);
    berry.rotation.x = pitch;
    berry.scale.setScalar(index < 6 ? .88 : .81);
    buildStrawberry(berry);
  }
}

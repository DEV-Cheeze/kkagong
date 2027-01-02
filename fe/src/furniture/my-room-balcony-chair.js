import { box, rod, roundedBlock } from '../scene-mesh.js';

export function buildBalconyChair(chair) {
  for (const x of [-.30, .30]) for (const z of [-.247, .248]) {
    rod(chair, '#544e46', [x * 1.10, .017, z * 1.23], [x, .431, z], .031, 6);
  }
  for (const x of [-.30, .30]) {
    rod(chair, '#665547', [x, .353, -.258], [x, .968, -.361], .035, 6);
    box(chair, '#655a4a', x, .396, .008, .071, .067, .656);
  }
  roundedBlock(chair, '#788879', 0, .441, .015, .661, .060, .588, .065);
  for (const [i, y] of [.65, .77, .89].entries()) {
    box(chair, ['#946e4d', '#aa8260', '#b48c67'][i], 0, y, -.277 - (y - .65) * .17, .650, .095, .047);
  }
}

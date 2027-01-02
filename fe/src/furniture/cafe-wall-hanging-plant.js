import { box, groupAt, randomFrom, rod } from '../scene-mesh.js';
import { buildWindowLeaf, buildWindowPot, plantMaterials, plantStem } from './cafe-window-plant-mesh.js';

const [cream, clay, slate, stem, ...leaves] = plantMaterials([
  '#ddd7c7', '#a7684f', '#4b5146', '#657846', '#395e35', '#577e43', '#689347', '#89a558'
]);
const wallHook = '#5e5144';
const pots = [
  { color: cream, cord: '#c5b597', radius: .155, height: .20, length: .81, spread: .24, drop: .30, leaf: .086 },
  { color: slate, cord: '#58524a', radius: .141, height: .19, length: .69, spread: .29, drop: .48, leaf: .12 },
  { color: clay, cord: '#a19582', radius: .175, height: .21, length: .75, spread: .31, drop: .36, leaf: .105 }
];

export function buildWallHangingPlant(parent, index) {
  const { color, cord, radius, height, length, spread, drop, leaf } = pots[index];
  const depth = .36;
  const plant = groupAt(parent, 0, 0, depth);
  buildWindowPot(plant, radius, height, .55, color);

  box(parent, wallHook, 0, length + .106, .013, .058, .150, .026, false);
  rod(parent, wallHook, [0, length + .153, .021], [0, length + .022, depth], .012, 12, false);
  rod(parent, wallHook, [0, length + .012, .025], [0, length + .052, .26], .008, 10, false);
  rod(plant, cord, [0, length + .018, 0], [0, length - .068, 0], .009, 8, false);
  for (let i = 0; i < 3; i++) {
    const angle = .20 + (2 * Math.PI * i) / 3;
    rod(plant, cord, [0, length - .065, 0],
      [radius * .94 * Math.cos(angle), height * .74, radius * .94 * Math.sin(angle)], .006, 8, false);
  }

  const random = randomFrom(4087 + 991 * index);
  for (let i = 0; i < 6; i++) {
    const angle = Math.PI / 9 + i * 2 * Math.PI / 6;
    const across = Math.cos(angle);
    const forward = Math.sin(angle);
    const reach = spread * (.83 + .28 * random());
    const fall = drop * (.46 + .64 * random());
    const vine = plantStem(plant, [[across * .037, height * .81, forward * .028],
      [across * .11, height + .092, forward * .102], [across * reach, height + .023, forward * reach * .66],
      [across * reach * .95, height - fall * .46, forward * reach * .73],
      [across * reach * .88 - .034 * forward, height - fall, forward * reach * .69 + .037 * across]], .008, stem, 18);
    for (const [j, at] of [.12, .24, .37, .50, .64, .78, .91].entries()) {
      const base = vine.getPointAt(at).toArray();
      const side = j % 2 ? -1 : 1;
      const heading = angle + side * (.57 + random() * .46);
      const size = leaf * (.83 + .45 * random()) * (1.22 - .38 * at);
      const tip = [base[0] + Math.cos(heading) * size, base[1] + (.050 - at * .109),
        base[2] + Math.sin(heading) * size * .78];
      buildWindowLeaf(plant, base, tip, size * (index === 0 ? .61 : .80), leaves[(i + j + index) % leaves.length],
        { shape: index === 0 ? 'small' : 'broad', roll: side * (.27 + .35 * random()) });
    }
  }
}

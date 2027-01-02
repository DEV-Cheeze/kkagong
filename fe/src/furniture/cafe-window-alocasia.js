import { buildWindowLeaf, buildWindowPot, plantMaterials, plantStem } from './cafe-window-plant-mesh.js';

const [pot, stem, vein, ...leaves] = plantMaterials([
  '#737d74', '#6b8058', '#8da276', '#446447', '#547e52', '#476d49', '#678559'
]);

export function buildWindowAlocasia(parent) {
  buildWindowPot(parent, .226, .267, .73, pot);
  for (const [index, [start, bend, join, tip, width]] of [
    [[-.02, .225, -.04], [-.045, .72, -.08], [.020, 1.105, -.058], [.37, 1.00, -.23], .39],
    [[.04, .225, .04], [.095, .57, .004], [.14, .855, -.025], [.45, .69, -.14], .31],
    [[-.05, .225, .02], [-.13, .61, .04], [-.123, .967, .015], [-.47, .83, -.10], .38],
    [[.03, .225, -.02], [.04, .51, .125], [.075, .76, .20], [.215, .65, .43], .27],
    [[-.02, .225, .05], [-.05, .44, -.17], [-.03, .68, -.21], [-.235, .55, -.46], .29]
  ].entries()) {
    plantStem(parent, [start, bend, join], .009, stem);
    buildWindowLeaf(parent, join, tip, width, leaves[index % leaves.length],
      { vein, roll: [-.39, .35, .41, -.29, .23][index] });
  }
}

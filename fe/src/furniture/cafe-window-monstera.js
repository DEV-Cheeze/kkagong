import { buildWindowLeaf, buildWindowPot, plantMaterials, plantStem } from './cafe-window-plant-mesh.js';

const [pot, stem, vein, ...leaves] = plantMaterials([
  '#b4b2a2', '#657c4c', '#718e53', '#3c5935', '#4b703d', '#355738', '#537443', '#436641'
]);

export function buildWindowMonstera(parent) {
  buildWindowPot(parent, .295, .382, .63, pot);
  for (const [index, [start, bend, join, tip, width]] of [
    [[-.08, .33, .01], [-.12, .96, .055], [.15, 1.64, .018], [.66, 1.54, -.17], .53],
    [[.03, .33, -.07], [.08, .89, -.10], [-.115, 1.39, -.078], [-.56, 1.24, -.37], .58],
    [[.10, .33, .035], [.21, .81, .01], [.29, 1.19, -.17], [.72, 1.08, -.33], .43],
    [[-.10, .33, .08], [-.25, .81, .02], [-.28, 1.09, .08], [-.69, .91, -.025], .43],
    [[.07, .33, .09], [.06, .80, .24], [-.045, 1.30, .26], [-.36, 1.27, .50], .40],
    [[-.03, .33, -.09], [.02, .62, -.18], [.09, .88, -.23], [.10, .75, -.59], .33]
  ].entries()) {
    plantStem(parent, [start, bend, join], index < 2 ? .013 : .010, stem);
    buildWindowLeaf(parent, join, tip, width, leaves[index % leaves.length],
      { shape: 'lobed', vein, roll: [-.22, .38, -.42, .33, -.24, .42][index] });
  }
}

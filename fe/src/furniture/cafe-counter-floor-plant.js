import { buildWindowLeaf as buildLeaf, buildWindowPot as buildPot, plantMaterials, plantStem } from './cafe-window-plant-mesh.js';

const [pot, trunkColor, stalk, ...greens] = plantMaterials([
  '#b1ac97', '#686047', '#69754d', '#3b543a', '#49603e', '#586f46', '#657b4e'
]);

export function buildCounterFloorPlant(parent) {
  buildPot(parent, .210, .322, .74, pot);
  const trunk = plantStem(parent, [
    [-.023, .281, .014], [-.047, .620, .022], [-.012, .93, .009],
    [.072, 1.24, -.026], [.157, 1.57, -.035], [.117, 1.76, .002]
  ], .017, trunkColor, 24);

  // The leaflet clusters preserve the asymmetrical silhouette visible above the table.
  for (const [attach, bend, hub, angle, reach, drop] of [
    [.22, [-.004, .64, .046], [.113, .723, .134], .91, .15, .095],
    [.36, [-.093, .85, -.014], [-.140, .942, .046], 2.67, .16, .100],
    [.52, [.153, 1.095, .083], [.282, 1.129, .117], .30, .20, .12],
    [.59, [-.037, 1.185, .035], [-.146, 1.232, .063], 2.57, .19, .091],
    [.73, [.227, 1.370, -.047], [.356, 1.396, -.011], .20, .20, .095],
    [.83, [.101, 1.506, -.119], [.035, 1.542, -.133], 3.60, .14, .081],
    [.98, [.147, 1.735, .032], [.191, 1.751, .067], .54, .124, .078]
  ]) {
    const start = trunk.getPointAt(attach).toArray();
    plantStem(parent, [start, bend, hub], .010, stalk, 10);
    for (const [index, [spread, length, tilt]] of [
      [-1.26, .73, -.54], [-.60, .93, .39], [.02, 1, -.25], [.68, .87, .44], [1.34, .66, -.52]
    ].entries()) {
      const direction = angle + spread;
      const x = Math.cos(direction);
      const z = Math.sin(direction);
      const base = [hub[0] + x * .023, hub[1] + .008, hub[2] + z * .023];
      const tip = [hub[0] + x * reach * length, hub[1] - drop * length, hub[2] + z * reach * length];
      const rise = [hub[0] + x * .012, hub[1] + .007, hub[2] + z * .012];
      plantStem(parent, [hub, rise, base], .004, stalk, 4);
      buildLeaf(parent, base, tip, reach * (.34 - .032 * Math.abs(spread)),
        greens[(index + Math.round(attach * 10)) % greens.length], { roll: tilt });
    }
  }
}

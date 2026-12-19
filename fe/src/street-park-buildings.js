import { box, groupAt } from './cafe-map.js';
import { cladOfficeWall, pane } from './street-architecture.js';

const ashStone = ['#b7b9ad', '#dadcd1', '#d2d5ca', '#cbd0c5', '#e0dfd6'];
const ivoryStone = ['#bfbdb0', '#e2dfd4', '#d9d7cc', '#dfdcd1', '#d1d0c4'];

function officeBlock(town, lamps, glass, {
  id, x, z, yaw = 0, width, depth, height, levels, columns, sideColumns, palette, seed
}) {
  const building = groupAt(town, x, 0, z, yaw);
  const openings = levels.flatMap((y, row) => columns.map(([x, w], col) => ({
    x, y, w, h: row === 0 ? 1.35 : .92, panes: col % 3 === 1 ? 3 : 2
  })));
  box(building, palette[2], 0, height / 2, (depth + .29) / 2, width - .44, height, depth - .29, false);
  cladOfficeWall(building, width, .12, height, openings, glass, seed, palette);
  const right = yaw ? 1 : -1;
  const returnWall = groupAt(building, right * width / 2, 0, depth / 2, -right * Math.PI / 2);
  const sideOpenings = levels.flatMap((y, row) => sideColumns.map(([x, w]) => ({
    x, y, w, h: row === 0 ? 1.35 : .90, panes: 2
  })));
  cladOfficeWall(returnWall, depth, .12, height, sideOpenings, glass, seed + 1, palette);
  box(building, palette[1], 0, height + .014, depth / 2, width + .14, .15, depth + .13, false);
  box(building, palette[0], 0, .28, -.017, width + .025, .34, .09, false);
  box(returnWall, palette[0], 0, .28, -.017, depth + .035, .34, .09, false);
  for (const row of [1, levels.length - 2]) {
    const column = row % columns.length;
    const [x, w] = columns[column];
    const lights = lamps.circuit(id + '-' + row);
    const panes = column % 3 === 1 ? 3 : 2;
    const paneWidth = (w - .102) / panes;
    lights.window(building, x + (panes === 2 ? paneWidth / 2 : 0), levels[row], .135,
      paneWidth - .028, .81, row % 2 === 0);
    const [sideX, sideWidth] = sideColumns[row % sideColumns.length];
    lights.window(returnWall, sideX - (sideWidth - .102) / 4, levels[row], .135, sideWidth / 2 - .08, .79, true);
  }
  return building;
}

export function buildParkBuildings(town, lamps, glass) {
  // Low limestone façades line the back of the park on the two streets.
  const west = officeBlock(town, lamps, glass, {
    id: 'park-stone-office', x: 25.83, z: 37.18, width: 9.36, depth: 6.68, height: 10.25,
    levels: [1.57, 3.51, 5.44, 7.38, 9.17],
    columns: [[-3.37,1.54],[-1.14,1.73],[1.02,1.58],[3.26,1.82]],
    sideColumns: [[-1.79,1.78],[.86,1.82]], palette: ashStone, seed: 5703
  });
  box(west, '#535c5b', .51, 10.57, 4.22, 7.08, .55, 3.54, false);
  box(west, '#bfc4b8', 1.42, 10.98, 4.87, 3.35, .52, 2.30, false);
  box(west, '#b4b8ab', -2.19, 2.41, -.11, 4.16, .16, .26, false);

  const east = officeBlock(town, lamps, glass, {
    id: 'park-limestone-office', x: 35.55, z: 37.52, width: 9.67, depth: 7.20, height: 10.83,
    levels: [1.51, 3.58, 5.68, 7.65, 9.57],
    columns: [[-3.30,2.42],[.02,2.40],[3.34,2.38]],
    sideColumns: [[-2.21,1.8],[.10,1.85],[2.18,1.57]], palette: ivoryStone, seed: 5727
  });
  for (const y of [2.63, 8.72]) box(east, '#c7c9be', 0, y, -.034, 9.67, .105, .20, false);
  box(east, '#b7bbb1', 2.94, 11.17, 4.59, 3.20, .57, 3.34, false);

  const wing = officeBlock(town, lamps, glass, {
    id: 'park-corner-office', x: 41.96, z: 31.42, yaw: Math.PI / 2,
    width: 12.17, depth: 7.76, height: 10.93, levels: [1.59, 3.61, 5.57, 7.62, 9.66],
    columns: [[-4.81,1.58],[-2.58,1.76],[-.20,1.96],[2.15,1.70],[4.51,1.84]],
    sideColumns: [[-2.57,1.73],[-.20,2.32],[2.30,1.81]], palette: ashStone, seed: 5739
  });
  box(wing, '#aeb5a9', -1.45, 3.60, -.081, .16, 6.41, .18, false);
  box(wing, '#c5c8bc', 1.00, 2.64, -.092, 8.02, .105, .25, false);
  box(wing, '#a6ada1', -.53, 11.30, 4.47, 7.14, .65, 3.97, false);
  box(wing, '#c9cfc3', -.53, 11.62, 4.47, 7.26, .077, 4.09, false);

  // The narrower tower remains visible above the lower roofline.
  const tower = officeBlock(town, lamps, glass, {
    id: 'park-upper-office', x: 51.14, z: 34.56, yaw: Math.PI / 2,
    width: 8.20, depth: 6.45, height: 14.59, levels: [1.72, 3.76, 5.82, 7.88, 9.92, 11.97, 13.69],
    columns: [[-2.83,1.62],[-.68,1.98],[1.64,1.65],[3.10,.76]],
    sideColumns: [[-1.70,1.77],[.72,1.68]], palette: ivoryStone, seed: 5763
  });
  box(tower, '#d9dacd', .57, 7.43, -.021, .35, 14.80, .25, false);
  box(tower, '#bfc3b8', -1.06, 14.89, 3.41, 4.05, .54, 3.28, false);
  pane(tower, glass[1], -1.55, 14.91, 1.73, 1.28, .26, { sill: false });
}

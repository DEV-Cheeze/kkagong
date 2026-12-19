import { batch, box, canvasTexture, groupAt } from './cafe-map.js';

export function makeRiverfrontBuilding(parent, palette, bankY) {
  const building = groupAt(parent);
  building.name = 'balcony-building';
  const masonry = palette.tone('#a6a092', '#626666');
  const side = palette.tone('#8d8a80', '#4a5055');
  const sill = palette.tone('#beb4a2', '#76736e');
  const fascia = palette.tone('#9c9080', '#545451');
  const metal = palette.tone('#697273', '#353f45');
  const walk = palette.tone('#aba799', '#535c5b');
  const seam = palette.tone('#84817a', '#414949');
  const stone = palette.tone('#858278', '#464e4c');

  // The river-facing wing continues below and beside the balcony.
  box(building, masonry, -.34, (bankY - .19) / 2, -.14, 10.6, -.19 - bankY, 5.43, false);
  box(building, stone, -.34, bankY + .19, -2.91, 10.66, .379, .242, false);
  box(building, fascia, -.34, -.212, -2.91, 10.68, .27, .228, false);
  box(building, sill, -.34, -.073, -2.91, 10.72, .068, .259, false);
  const panes = palette.facade(...[false, true].map(night => canvasTexture(53, 69, ctx => {
    ctx.fillStyle = night ? '#2c3b46' : '#668086';
    ctx.fillRect(0, 0, 53, 69);
    ctx.fillStyle = night ? '#837454' : '#849a97';
    ctx.fillRect(30, 4, 19, 57);
    ctx.fillStyle = night ? '#b39b6d' : '#a8b1a4';
    ctx.fillRect(44, 6, 4, 54);
    ctx.fillStyle = night ? '#3d4140' : '#566760';
    ctx.fillRect(4, 47, 45, 8);
    ctx.fillStyle = night ? '#222e37' : '#58666a';
    ctx.fillRect(25, 0, 4, 69);
    ctx.fillRect(0, 29, 53, 3);
  })));
  for (const x of [-4.65, -2.83, -1.00, .81, 2.65, 4.48]) {
    box(building, side, x - .81, -1.55, -2.938, .132, 2.56, .218, false);
    box(building, metal, x, -1.52, -2.907, 1.289, 1.69, .180, false);
    box(building, panes, x, -1.52, -3.006, 1.166, 1.55, .035, false);
    box(building, sill, x, -2.37, -3.001, 1.393, .085, .276, false);
  }

  // Columns continue down onto the path, with a matching slab above the seat.
  for (const x of [-.66, 3.08]) {
    box(building, side, x, (bankY - .23) / 2, -4.64, .208, -.23 - bankY, .245, false);
    box(building, stone, x, bankY + .135, -4.64, .353, .27, .376, false);
    box(building, side, x, 1.64, -3.346, .218, 3.31, 1.106, false);
    box(building, sill, x, 1.67, -3.87, .255, 3.33, .138, false);
    box(building, fascia, x, .093, -3.34, .238, .188, 1.14, false);
    for (const y of [.76, 1.49, 2.22, 2.95]) {
      box(building, fascia, x, y, -3.325, .222, .025, 1.08, false);
    }
  }
  box(building, fascia, 1.21, 3.25, -3.932, 4.11, .259, 2.31, false);
  box(building, sill, 1.21, 3.287, -5.019, 4.17, .101, .167, false);
  for (const x of [-.78, 3.20]) box(building, masonry, x, 3.65, -3.615, .24, .56, 1.69, false);

  // The ground plane is already continuous under these entry pavers and planted beds.
  box(building, walk, -.35, bankY + .034, -4.18, 10.9, .067, 2.20, false);
  for (let i = 0; i < 15; i++) {
    box(building, seam, -5.47 + i * .73, bankY + .068, -4.18, .015, .009, 2.20, false);
  }
  for (const z of [-4.80, -3.94, -3.4]) {
    box(building, seam, -.35, bankY + .069, z, 10.9, .009, .013, false);
  }
  for (const x of [-4.7, -2.17, 4.10]) {
    box(building, stone, x, bankY + .14, -5.22, 1.41, .28, .72, false);
    box(building, sill, x, bankY + .289, -5.22, 1.46, .050, .77, false);
    box(building, palette.tone('#5c704e', '#30463d'), x, bankY + .378, -5.22, 1.24, .19, .56, false);
  }
  batch(building);
  return building;
}

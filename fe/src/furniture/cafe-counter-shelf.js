import { box } from '../scene-mesh.js';

export function buildCounterShelf(shelf, lower, upper) {
  return [lower, upper].map(y => {
    box(shelf, '#755238', -.93, y - .05, .135, 3.89, .090, .468);
    box(shelf, '#c7905c', -.93, y - .019, .175, 3.96, .067, .51);
    const top = box(shelf, '#eec087', -.93, y + .023, .173, 3.973, .032, .517);
    for (const x of [-2.43, .58]) {
      box(shelf, '#a17a55', x, y - .155, .022, .082, .225, .131);
      box(shelf, '#775c43', x, y - .081, .178, .070, .089, .215);
    }
    return top;
  });
}

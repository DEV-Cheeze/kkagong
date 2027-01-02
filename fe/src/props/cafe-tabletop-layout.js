// Offsets from each table centre in scene units.
const rightChairPlacement = { laptop: [-.34, 0], drink: [-.28, .427] };
const rightBenchPlacement = { laptop: [.34, 0], drink: [.28, -.427] };

const placements = {
  'window-a': { laptop: [.296, -.446], drink: [.002, -.06] },
  'window-b': { laptop: [.262, .403], drink: [.091, .825] },
  'window-bench-2': { laptop: [-.346, -.373], drink: [-.213, -.795] },
  'window-bench-3': { laptop: [-.331, .385], drink: [-.185, .807] },
  'wall-a': { laptop: [.249, .018], drink: [-.043, -.37] },
  'lower-bench-1': { laptop: [-.334, .029], drink: [-.136, .451] },
  'counter-a': { laptop: [.016, -.253], drink: [-.371, -.024] },
  'counter-b': { laptop: [-.009, .257], drink: [.38, .025] },
  'long-a': { laptop: [-.223, -.487], drink: [-.021, -.065] },
  'long-b': { laptop: [-.247, .4], drink: [.023, .806] },
  'counter-bench-1': { laptop: [.339, -.389], drink: [.145, -.811] },
  'counter-bench-2': { laptop: [.361, .488], drink: [.212, .066] },
  'right-a': rightChairPlacement,
  'right-b': rightChairPlacement,
  'right-bench-1': rightBenchPlacement,
  'right-front-bench-2': rightBenchPlacement,
  'entry-a': { laptop: [-.25, -.021], drink: [-.033, .357] },
  'entry-b': { laptop: [.25, .021], drink: [.033, -.357] }
};

export function cafeDrinkSpot(seat) {
  if (!Object.hasOwn(placements, seat.id)) return null;
  const [x, z] = placements[seat.id].drink;
  return { x: seat.tabletop.x + x, z: seat.tabletop.z + z };
}

export function cafeTabletopLayout(seat) {
  if (!Object.hasOwn(placements, seat.id)) return null;
  const [x, z] = placements[seat.id].laptop;
  const top = seat.tabletop;
  return {
    laptop: {
      x: top.x + x, z: top.z + z, yaw: seat.heading + Math.PI,
      scale: Math.min(1, Math.min(...top.surfaceSize) / 1.08)
    },
    drink: cafeDrinkSpot(seat)
  };
}

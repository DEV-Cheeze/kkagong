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
  'counter-a': { laptop: [.016, -.253], drink: [-.437, -.024], cup: [-.371, -.024] },
  'counter-b': { laptop: [-.009, .257], drink: [.44, .025], cup: [.38, .025] },
  'long-a': { laptop: [-.223, -.487], drink: [-.021, -.065] },
  'long-b': { laptop: [-.247, .4], drink: [.023, .806] },
  'counter-bench-1': { laptop: [.339, -.389], drink: [.145, -.811] },
  'counter-bench-2': { laptop: [.361, .488], drink: [.212, .066] },
  'right-a': rightChairPlacement,
  'right-b': rightChairPlacement,
  'right-bench-1': rightBenchPlacement,
  'right-front-bench-2': rightBenchPlacement,
  'entry-a': { laptop: [-.25, -.021], drink: [.060, .403], cup: [-.033, .357] },
  'entry-b': { laptop: [.25, .021], drink: [-.060, -.403], cup: [.033, -.357] }
};

export function cafeTabletopLayout(seat) {
  const placement = placements[seat.id];
  if (!placement) return null;
  const top = seat.tabletop;
  const [width, depth] = top.surfaceSize;
  const [[x, z], [cupX, cupZ]] = [placement.laptop, placement.drink];
  // Fit the positions and footprint together to the current table geometry.
  const fit = top.depth ? Math.min(
    width / (2 * Math.max(Math.abs(x) + .36, Math.abs(cupX) + .14)),
    depth / (2 * Math.max(Math.abs(z) + .36, Math.abs(cupZ) + .14))
  ) : Math.min(width, depth) / (2 * Math.max(Math.hypot(x, z) + .36, Math.hypot(cupX, cupZ) + .14));
  const scale = Math.min(1, fit);
  const [drinkX, drinkZ] = placement.cup ?? placement.drink;
  return {
    laptop: { x: top.x + x * scale, z: top.z + z * scale, yaw: seat.heading + Math.PI, scale },
    drink: { x: top.x + drinkX, z: top.z + drinkZ }
  };
}

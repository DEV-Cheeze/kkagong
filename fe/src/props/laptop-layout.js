import { laptopFootprint } from './laptop.js';
import { cafeTabletopLayout } from './cafe-tabletop-layout.js';

export function tabletopSeatAnchorZ(seat) {
  const top = seat.tabletop;
  const halfStraightLength = (top.straightLength ?? 0) / 2;
  return Math.max(top.z - halfStraightLength, Math.min(top.z + halfStraightLength, seat.z));
}

export function laptopLayout(seat) {
  const top = seat.tabletop;
  if (top.laptopSpot) return { laptop: top.laptopSpot, drink: top.laptopDrinkSpot };
  const cafeLayout = cafeTabletopLayout(seat);
  if (cafeLayout) return cafeLayout;

  const rectangular = Boolean(top.depth);
  const anchorZ = tabletopSeatAnchorZ(seat);
  const dx = seat.x - top.x;
  const dz = seat.z - anchorZ;
  const alongSide = top.straightLength > 0 && Math.abs(dx) > Math.abs(dz);
  const distance = Math.hypot(dx, dz);
  const nearX = rectangular || alongSide ? Math.sign(dx) : distance ? dx / distance : Math.sin(seat.heading);
  const nearZ = rectangular || alongSide ? 0 : distance ? dz / distance : Math.cos(seat.heading);
  const z = rectangular ? anchorZ + Math.max(-.45, Math.min(.45, dz)) : anchorZ;
  const at = (side, near) => ({
    x: top.x + nearZ * side + nearX * near,
    z: z - nearX * side + nearZ * near
  });
  const yaw = Math.atan2(nearX, nearZ);
  const span = Math.min(...top.surfaceSize);

  // Keep both items inside the balcony table's small round top.
  if (span < .65) {
    return {
      laptop: { ...at(-.072, .026), yaw, scale: .49 },
      drink: { ...at(.152, -.019), scale: .61 }
    };
  }
  const scale = Math.min(1, span / 1.08);
  const sideDirection = alongSide && nearX * (seat.z - top.z) > 0 ? -1 : 1;
  const side = (rectangular ? -.122 : alongSide ? -.08 : -.057) * scale;
  const edge = span / 2 - .012;
  const outerSide = laptopFootprint.halfWidth * scale + Math.abs(side);
  const frontLimit = rectangular ? edge : Math.sqrt(Math.max(0, edge ** 2 - outerSide ** 2));
  const near = Math.min(.316 * scale, frontLimit - laptopFootprint.front * scale);
  const drinkSide = (rectangular ? .343 : alongSide ? .35 : .386) * scale;
  const drinkSetback = (rectangular ? .058 : .133) * scale;
  const laptop = at(sideDirection * side, near);
  const laptopYaw = alongSide ? Math.atan2(seat.x - laptop.x, seat.z - laptop.z) : yaw;
  return {
    laptop: { ...laptop, yaw: laptopYaw, scale },
    drink: at(sideDirection * drinkSide, near - drinkSetback)
  };
}

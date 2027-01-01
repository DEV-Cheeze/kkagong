const clearance = .006;

export function tabletopPropArea({ x, z, yaw, scale = 1 }, surfaceY, footprint) {
  const { halfWidth, front, back, height } = footprint;
  const sin = Math.sin(yaw);
  const cos = Math.cos(yaw);
  const centerShift = (front - back) * scale / 2;
  return {
    x: x + sin * centerShift, z: z + cos * centerShift, sin, cos, scale, footprint,
    halfWidth: halfWidth * scale + clearance,
    halfDepth: (front + back) * scale / 2 + clearance,
    bottomY: surfaceY, topY: surfaceY + .003 + height * scale + clearance
  };
}

export function overlapsCup(area, cup) {
  const { scale } = area;
  const { front, back, hingeHeight, hingeReach, lidSlope } = area.footprint;
  const height = (cup.topY ?? area.topY) - area.bottomY;
  // A short cup can fit behind the base where the raised lid passes over it.
  const lidReach = hingeHeight === undefined ? back * scale
    : hingeReach * scale + Math.max(0, height - hingeHeight * scale) * lidSlope;
  const depthRemoved = back * scale - Math.max(front * scale, Math.min(back * scale, lidReach));
  const dx = cup.x - area.x - area.sin * depthRemoved / 2;
  const dz = cup.z - area.z - area.cos * depthRemoved / 2;
  const outsideX = Math.max(0, Math.abs(dx * area.cos - dz * area.sin) - area.halfWidth);
  const outsideZ = Math.max(0, Math.abs(dx * area.sin + dz * area.cos) - (area.halfDepth - depthRemoved / 2));
  return Math.hypot(outsideX, outsideZ) <= cup.radius;
}

export function overlapsCupBox(cup, box) {
  if (box.max.y < cup.bottomY || box.min.y > cup.topY) return false;
  const outsideX = Math.max(0, box.min.x - cup.x, cup.x - box.max.x);
  const outsideZ = Math.max(0, box.min.z - cup.z, cup.z - box.max.z);
  return Math.hypot(outsideX, outsideZ) <= cup.radius;
}

export function overlapsTabletopAreas(area, other) {
  if (other.topY < area.bottomY || other.bottomY > area.topY) return false;

  const dx = other.x - area.x;
  const dz = other.z - area.z;
  const cos = Math.abs(area.cos * other.cos + area.sin * other.sin);
  const sin = Math.abs(area.cos * other.sin - area.sin * other.cos);
  return Math.abs(dx * area.cos - dz * area.sin) <= area.halfWidth + other.halfWidth * cos + other.halfDepth * sin
    && Math.abs(dx * area.sin + dz * area.cos) <= area.halfDepth + other.halfWidth * sin + other.halfDepth * cos
    && Math.abs(dx * other.cos - dz * other.sin) <= other.halfWidth + area.halfWidth * cos + area.halfDepth * sin
    && Math.abs(dx * other.sin + dz * other.cos) <= other.halfDepth + area.halfWidth * sin + area.halfDepth * cos;
}

export function overlapsTabletopBox(area, box) {
  return overlapsTabletopAreas(area, {
    x: (box.min.x + box.max.x) / 2, z: (box.min.z + box.max.z) / 2,
    halfWidth: (box.max.x - box.min.x) / 2, halfDepth: (box.max.z - box.min.z) / 2,
    sin: 0, cos: 1, bottomY: box.min.y, topY: box.max.y
  });
}

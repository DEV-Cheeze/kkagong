import { cylinder, groupAt, lathe } from '../scene-mesh.js';
import { room } from '../cafe-lighting.js';
import { tableSteel, tableSurface } from './cafe-steel.js';

function extendTableProfile(geometry, straightLength) {
  const { segments, points } = geometry.parameters;
  const { position, normal } = geometry.attributes;
  const arcSegments = segments - 2;
  const halfLength = straightLength / 2;

  // Use two rows for each straight side, joining the ends of the semicircles.
  for (let row = 0; row <= segments; row++) {
    const firstArc = row <= arcSegments / 2;
    const arcStep = firstArc ? row : Math.min(row - 1, arcSegments);
    const angle = arcStep * 2 * Math.PI / arcSegments - Math.PI / 2;
    const originalAngle = row * 2 * Math.PI / segments;
    const offset = firstArc || row === segments ? halfLength : -halfLength;
    const sin = Math.sin(angle - originalAngle);
    const cos = Math.cos(angle - originalAngle);
    for (const [column, point] of points.entries()) {
      const vertex = row * points.length + column;
      position.setXYZ(vertex, point.x * Math.sin(angle), point.y, point.x * Math.cos(angle) + offset);
      const nx = normal.getX(vertex);
      const nz = normal.getZ(vertex);
      normal.setXYZ(vertex, nx * cos + nz * sin, normal.getY(vertex), nz * cos - nx * sin);
    }
  }
}

export function buildRoundTable(g, radius, topY, topThickness, straightLength = 0) {
  const { rim, support, base } = tableSteel();
  const surfaceY = topY + topThickness / 2;
  const underside = surfaceY - .019;
  lathe(g, base, [
    [0, .006], [.289, .006], [.298, .010], [.300, .017], [.297, .024],
    [.281, .033], [.248, .040], [.062, .049], [0, .049]
  ], 0, 0, 0, 64);
  const foot = .044;
  const shaftHeight = underside - foot + .004;
  cylinder(g, support, 0, foot + shaftHeight / 2, 0, .055, shaftHeight, 40);

  const top = groupAt(g);
  // Keep the tabletop circular after the cafe's interior is scaled along x.
  top.scale.z = room.widthScale;
  const sides = 72;
  function addProfile(color, profile) {
    const mesh = lathe(top, color, profile, 0, 0, 0, straightLength ? sides + 2 : sides);
    if (straightLength) extendTableProfile(mesh.geometry, straightLength / top.scale.z);
  }
  const outer = radius + .013;
  const inner = outer - .0038;
  const bevel = .0014;
  // The frame wraps the side of the slab with a narrow fold over each white face.
  addProfile(tableSurface, [[0, underside], [inner, underside]]);
  addProfile(tableSurface, [[inner, surfaceY], [0, surfaceY]]);
  addProfile(rim, [
    [inner, underside], [outer - bevel, underside], [outer, underside + bevel],
    [outer, surfaceY - bevel], [outer - bevel, surfaceY], [inner, surfaceY]
  ]);
}

import { MathUtils } from '../vendor/three.module.min.js';
import { box } from '../scene-mesh.js';

const rows = [-.044, -.016, .016, .044];
const divisions = 18;
const slatWidth = .008;
const ribWidth = .012;
const ribDepth = .091;

export function displayIntake(width, depth, level) {
  return { width: width + .023, span: width, depth: .096, z: depth / 2 - .082, y: level + .0075 };
}

export function buildDisplayIntake(parent, { span, z, y }, trim, aluminum) {
  box(parent, '#454a45', 0, y - .007, z, span, .004, .086, false);
  for (const row of rows) box(parent, trim, 0, y - .0035, z + row, span + .023, .006, slatWidth, false);
  for (let i = 0; i <= divisions; i++) {
    box(parent, aluminum, span * (i / divisions - .5), y - .0035, z, ribWidth, .007, ribDepth, false);
  }
}

export function intakeMetalCoverage(intake, u, v) {
  const x = (u - .5) * intake.width;
  const z = (v - .5) * intake.depth;
  const pitch = intake.span / divisions;
  const at = Math.round(x / pitch) * pitch;
  const rib = Math.abs(z) < ribDepth / 2 && Math.abs(at) <= intake.span / 2 + .001
    ? 1 - MathUtils.smoothstep(Math.abs(x - at), .0035, ribWidth / 2) : 0;
  const distance = Math.min(...rows.map(row => Math.abs(z - row)));
  return Math.max(rib, 1 - MathUtils.smoothstep(distance, .002, slatWidth / 2));
}

import * as THREE from '../vendor/three.module.min.js';
import { lathe } from '../scene-mesh.js';

export const icedGlass = { base: .091, rim: .115, wall: .0036, foot: .004, bottom: .029, lip: .275 };
export const icedGlassSides = 72;
const clear = { transparent: true, depthWrite: false };
const noAbsorption = [0, 0, 0];
const glassWallFresnel = { base: .037, edge: .73, power: 4.2 };

export function opticalCupMaterial(color, opacity, stage, ior, distance, absorption = noAbsorption, settings = {}) {
  const material = new THREE.MeshLambertMaterial({ ...clear, color, opacity, ...settings });
  material.userData.cupRefraction = { stage, ior, distance, absorption };
  return material;
}

export function liquidSurfaceMaterial(map, { opacity = 1, distance = 0, absorption } = {}) {
  const settings = { map, side: THREE.DoubleSide };
  const material = distance > 0 ? opticalCupMaterial('#ffffff', opacity, 2, 1.333, distance, absorption, settings)
    : new THREE.MeshLambertMaterial({ ...clear, opacity, ...settings });
  material.userData.glassReflection = 'liquid';
  return material;
}

export function glassInnerRadius(shell, wall, y) {
  const next = shell.findIndex(([, height]) => height > y);
  if (next < 0) return shell.at(-1)[0] - wall;
  if (next === 0) return shell[0][0] - wall;
  const [inner, start] = shell[next - 1];
  const [outer, end] = shell[next];
  return THREE.MathUtils.lerp(inner, outer, (y - start) / (end - start)) - wall;
}

export function buildIcedGlass(parent, { name, sides, wall, bottom, shell, interior, heel, rim,
  wallFresnel = glassWallFresnel, outline = true }) {
  const shellFinish = opticalCupMaterial('#e5f0eb', .38, 3, 1.50, wall);
  shellFinish.userData.glassFresnel = wallFresnel;
  const heelFinish = opticalCupMaterial('#bacdc7', .42, 3, 1.50, bottom - heel[0][1]);
  heelFinish.userData.glassFresnel = { base: .21, edge: .85, power: 3 };
  const rimFinish = new THREE.MeshStandardMaterial({ ...clear, color: '#edf4ed', opacity: .54, roughness: .21 });
  const interiorFinish = new THREE.MeshLambertMaterial({ ...clear, opacity: .10, color: '#cadacc', side: THREE.BackSide });
  for (const material of [shellFinish, heelFinish, rimFinish]) material.userData.glassReflection = true;

  function part(suffix, material, points, order) {
    const mesh = lathe(parent, material, points, 0, 0, 0, sides, false);
    mesh.name = `${name}-${suffix}`;
    mesh.renderOrder = order;
    return mesh;
  }
  part('inner-glass', interiorFinish, interior, 16);
  for (const mesh of [part('glass-wall', shellFinish, shell, 22), part('glass-heel', heelFinish, heel, 22.1),
    part('glass-rim', rimFinish, rim, 24)]) {
    mesh.userData.tabletopShadowCaster = true;
    mesh.receiveShadow = true;
  }
  if (outline) {
    // Write the profile's depth so the pixel renderer can outline the clear glass.
    const contour = new THREE.MeshBasicMaterial({ transparent: true, colorWrite: false });
    part('glass-outline', contour, [...heel, ...shell.slice(1), ...rim.slice(1)], 25);
  }
}

export function buildCafeIcedGlass(parent) {
  const { base, rim, wall, foot, bottom, lip } = icedGlass;
  const shell = [[base, bottom], [rim - .0009, lip - .004]];
  const heel = [[0, foot], [base - .009, foot], [base - .004, foot + .002], [base - .001, foot + .006],
    [base + .001, foot + .012], [base + .001, foot + .019], [base, bottom]];
  const lipEdge = [[rim - .0009, lip - .004], [rim + .0007, lip - .002], [rim + .0003, lip + .0002],
    [rim - .0013, lip + .0008], [rim - wall + .0005, lip], [rim - wall, lip - .0024]];
  const interior = [[0, bottom - .002], [base - wall, bottom], [rim - wall, lip - .0024]];
  buildIcedGlass(parent, { name: 'iced', sides: icedGlassSides, wall, bottom, shell, interior, heel, rim: lipEdge });
}

import * as THREE from './vendor/three.module.min.js';

export const sunPaneLimit = 6;
export const sunBlockerLimit = 2;
export const sunlightShadowBias = .016;
export const minSunIncidence = .025;
export const minFloorIncidence = .28;
export const minShadowIncidence = .14;
export const sunFeather = { near: .014, growth: .0045, limit: .044, spillWidth: 1.9, spillStrength: .16, frameShade: .22 };
export const cafeSunFeather = { near: .032, growth: .012, limit: .104, spillWidth: 2.35, spillStrength: .29, frameShade: .12 };
const moonFeather = { near: .065, growth: .025, limit: .23, spillWidth: 2.1, spillStrength: .23, frameShade: 0 };
export const moonExposure = { dim: .18, bright: .60, gain: .36 };

export function moonlightEnergy(amount, brightness) {
  return amount * moonExposure.gain * (1 - THREE.MathUtils.smoothstep(brightness, moonExposure.dim, moonExposure.bright));
}

function projectBlockers(blockers, plane, [slopeX, slopeY]) {
  const length = Math.hypot(slopeX, slopeY);
  const cornerX = slopeY / length;
  const cornerY = -slopeX / length;
  return blockers.map(({ center: [x, y, z], halfSize: [w, h, d] }) => {
    const offset = z - plane;
    // A projected box is bounded by its horizontal, vertical and swept edges.
    return {
      bounds: [x - slopeX * offset, y - slopeY * offset, w + Math.abs(slopeX) * d, h + Math.abs(slopeY) * d],
      side: [cornerX, cornerY, Math.abs(cornerX) * w + Math.abs(cornerY) * h]
    };
  });
}

export function projectWindowLight(look, window, blind) {
  const moonlit = look.moonBeam >= .004;
  const amount = moonlit ? look.moonBeam : look.beam * look.sunOpacity;
  const vector = moonlit ? look.lunarVector : look.solarVector;
  if (!vector || !(amount >= .004)) return null;
  const [east, up, south] = vector;
  if (up <= .035 || south <= .075) return null;

  const direction = [east * window.facing, up, south * window.facing];
  const slope = [direction[0] / direction[2], direction[1] / direction[2]];
  const shadeTop = blind ? blind.bottom + (window.z - blind.z) * slope[1] : Infinity;
  const panes = [];
  const outline = [Infinity, Infinity, -Infinity, -Infinity];
  for (const opening of window.panes) {
    const depth = window.z - opening.z;
    const x = depth * slope[0];
    const y = depth * slope[1];
    const pane = [opening.left + x, opening.bottom + y, opening.right + x, Math.min(opening.top + y, shadeTop)];
    if (pane[3] <= pane[1]) continue;
    panes.push(pane);
    outline[0] = Math.min(outline[0], pane[0]);
    outline[1] = Math.min(outline[1], pane[1]);
    outline[2] = Math.max(outline[2], pane[2]);
    outline[3] = Math.max(outline[3], pane[3]);
  }
  if (!panes.length) return null;

  const tint = new THREE.Color(moonlit ? look.moonColor : look.beamColor).getHex(THREE.SRGBColorSpace);
  const feather = moonlit ? moonFeather : window.feather ?? sunFeather;
  return {
    min: window.min, max: window.max, z: window.z, direction, slope, outline, panes,
    blockers: projectBlockers(window.blockers ?? [], window.z, slope),
    spread: feather.growth / Math.max(.25, Math.abs(direction[2])), feather,
    amount, moonlit, sourceColor: moonlit ? look.moonColor : look.sunColor,
    color: [(tint >>> 16) / 255, (tint >>> 8 & 255) / 255, (tint & 255) / 255]
  };
}

function smoothedEdge(distance, radius) {
  const t = Math.max(0, Math.min(1, .5 + distance / (2 * radius)));
  return t * t * (3 - 2 * t);
}

function rectangleCoverage(rect, x, y, radius) {
  if (x < rect[0] - radius || y < rect[1] - radius || x > rect[2] + radius || y > rect[3] + radius) return 0;
  const across = smoothedEdge(x - rect[0], radius) - smoothedEdge(x - rect[2], radius);
  const height = smoothedEdge(y - rect[1], radius) - smoothedEdge(y - rect[3], radius);
  return across * height;
}

export function sampleWindowSunlight(light, x, y, z, sample) {
  const { min, max } = light;
  if (x < min[0] || x > max[0] || y < min[1] || y > max[1] || z < min[2] || z > max[2]) return false;
  const distance = light.z - z;
  const windowX = x + distance * light.slope[0];
  const windowY = y + distance * light.slope[1];
  const feather = light.feather ?? sunFeather;
  const radius = Math.min(feather.limit, feather.near + Math.abs(distance) * light.spread);
  const spillRadius = radius * feather.spillWidth;
  if (rectangleCoverage(light.outline, windowX, windowY, spillRadius) <= 0) return false;

  let blocked = 0;
  for (const { bounds: [centerX, centerY, halfX, halfY], side: [cornerX, cornerY, halfCorner] } of light.blockers ?? []) {
    const dx = windowX - centerX;
    const dy = windowY - centerY;
    const edge = Math.min(halfX - Math.abs(dx), halfY - Math.abs(dy), halfCorner - Math.abs(dx * cornerX + dy * cornerY));
    blocked = Math.max(blocked, smoothedEdge(edge, radius));
  }
  if (blocked >= 1) return false;
  const amount = light.amount * (1 - blocked);

  let panes = 0;
  let spread = 0;
  for (const pane of light.panes) {
    panes += rectangleCoverage(pane, windowX, windowY, radius);
    spread += rectangleCoverage(pane, windowX, windowY, spillRadius);
  }
  const outline = rectangleCoverage(light.outline, windowX, windowY, radius);
  const direct = Math.min(1, panes);
  const fringe = Math.max(0, Math.min(1, spread) - direct);
  sample.light = amount * (direct + fringe * feather.spillStrength);
  sample.shade = amount * feather.frameShade * Math.max(0, outline - panes);
  return true;
}

export function sunVisibilityAt(shadow, x, y, z, nx = 0, ny = 0, nz = 0, incidence = 1) {
  if (!shadow) return 1;
  const { view, projection, width, height, depth } = shadow;
  const lightX = view[0] * x + view[4] * y + view[8] * z + view[12];
  const lightY = view[1] * x + view[5] * y + view[9] * z + view[13];
  const px = (1 + lightX * projection[0] + projection[12]) * width / 2;
  const py = (1 - lightY * projection[5] - projection[13]) * height / 2;
  if (px < 0 || px >= width || py < 0 || py >= height) return 1;
  const sx = Math.max(0, Math.min(width - 1, px - .5));
  const sy = Math.max(0, Math.min(height - 1, py - .5));
  const x0 = Math.floor(sx);
  const y0 = Math.floor(sy);
  const x1 = Math.min(width - 1, x0 + 1);
  const y1 = Math.min(height - 1, y0 + 1);
  const fractionX = sx - x0;
  const fractionY = sy - y0;
  const distance = -(view[2] * x + view[6] * y + view[10] * z + view[14]) - sunlightShadowBias;
  // Compare each shadow texel against the receiving surface at that texel.
  // A sloped surface otherwise needs a bias large enough to erase contact shadows.
  const facing = Math.max(incidence, minShadowIncidence);
  const stepX = 2 * (view[0] * nx + view[4] * ny + view[8] * nz) / (projection[0] * width * facing);
  const stepY = -2 * (view[1] * nx + view[5] * ny + view[9] * nz) / (projection[5] * height * facing);
  const left = (x0 - sx) * stepX;
  const right = (x1 - sx) * stepX;
  const top = distance + (y0 - sy) * stepY;
  const bottom = distance + (y1 - sy) * stepY;
  const upper = (top + left <= depth[y0 * width + x0]) * (1 - fractionX) + (top + right <= depth[y0 * width + x1]) * fractionX;
  const lower = (bottom + left <= depth[y1 * width + x0]) * (1 - fractionX) + (bottom + right <= depth[y1 * width + x1]) * fractionX;
  return upper * (1 - fractionY) + lower * fractionY;
}

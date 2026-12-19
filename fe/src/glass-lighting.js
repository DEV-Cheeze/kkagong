import { ceilingLamps, room } from './cafe-lighting.js';
import { storefrontOpenings } from './cafe-map.js';
import { minFloorIncidence, minSunIncidence, sampleWindowSunlight, sunVisibilityAt } from './window-sunlight.js';

const panes = storefrontOpenings.map(({ left, right, bottom, top, z }) =>
  [left * room.widthScale, right * room.widthScale, bottom, top, room.frontZ + z]);
const lamps = ceilingLamps.map(({ source: [x, y, z], power }) => [x * room.widthScale, y, z, power]);
const floorWidth = room.halfWidth * room.widthScale;
const floorFront = room.frontZ;

export const glassWindowColor = [.81, .91, .97];
export const glassSunResponse = { shade: .26, scatter: .38, reflection: .60 };
export const glassFootLighting = { ambient: .163, lift: .78, tint: [.83, .94, 1], brightShade: .15 };
const amber = [1, .92, .77];
const white = [.97, .99, 1];

export function glassLightLevels(levels, daylight, transmission, appearance, flash) {
  levels[0] = Math.min(1, Math.max(0, (daylight - .053) / .947) ** .65 * (.75 + .25 * transmission) + .65 * flash);
  levels[1] = 1 - Math.exp(-.45 * appearance.strength);
}

export function glassLampColor(color, tone) {
  for (let i = 0; i < color.length; i++) color[i] = amber[i] + (white[i] - amber[i]) * tone;
}

function smoothstep(low, high, value) {
  const progress = Math.min(1, Math.max(0, (value - low) / (high - low)));
  return progress * progress * (3 - 2 * progress);
}

export function glassDirectSun(light, shadow, sample, x, y, z, nx, ny, nz) {
  const [sunX, sunY, sunZ] = light.direction;
  const incidence = nx * sunX + ny * sunY + nz * sunZ;
  if (incidence <= minSunIncidence || !sampleWindowSunlight(light, x, y, z, sample)) return 0;
  const facing = Math.min(1, incidence / Math.max(minFloorIncidence, sunY));
  return sample.light * facing * sunVisibilityAt(shadow, x, y, z, nx, ny, nz, incidence);
}

export function sampleGlassReflection(result, levels, x, y, z, rx, ry, rz) {
  let window = 0;
  if (levels[0] > 0 && rz > .02) {
    for (const [left, right, bottom, top, plane] of panes) {
      const distance = (plane - z) / rz;
      if (distance <= 0) continue;
      const px = x + distance * rx;
      const py = y + distance * ry;
      const feather = Math.min(.55, .095 + .045 * distance);
      const across = smoothstep(-feather, feather, px - left) - smoothstep(-feather, feather, px - right);
      const height = smoothstep(-feather, feather, py - bottom) - smoothstep(-feather, feather, py - top);
      window += across * height;
    }
    if (ry < -.04) {
      // The bright floor by the windows is also visible in the descending reflection.
      const distance = -y / ry;
      const edge = Math.min(floorWidth - Math.abs(x + distance * rx), floorFront - z - distance * rz);
      const bounce = smoothstep(floorFront - 5.5, floorFront - 1, z + distance * rz) * smoothstep(0, .40, edge);
      window = Math.max(window, .36 * bounce);
    }
  }
  let lamp = 0;
  if (levels[1] > 0) {
    for (const [lx, ly, lz, power] of lamps) {
      const dx = lx - x, dy = ly - y, dz = lz - z;
      const distanceSquared = dx * dx + dy * dy + dz * dz;
      if (distanceSquared > 45) continue;
      const along = dx * rx + dy * ry + dz * rz;
      const miss = distanceSquared - along * along;
      const size = .30 + .075 * along;
      const spot = along > 0 ? 1 - smoothstep(0, size * size, miss) : 0;
      const azimuth = (dx * rx + dz * rz) / Math.sqrt(Math.max(.001, (dx * dx + dz * dz) * (rx * rx + rz * rz)));
      const sheen = smoothstep(.77, 1, azimuth) ** 2 / (1 + .18 * distanceSquared);
      const highlight = (.37 * spot + .15 * sheen) * power;
      lamp += (1 - lamp) * highlight;
    }
  }
  result[0] = .30 * Math.min(1, window) * levels[0];
  result[1] = .72 * lamp * levels[1] * (1 - result[0]);
}

// Keep the reflected shapes and tints the same in the shader and the software renderer.
const vector = values => `vec${values.length}(${values.map(value => value.toFixed(5)).join(', ')})`;
export const glassReflectionShader = `
  uniform vec2 glassLight;
  uniform vec3 glassLightTint;
  const vec3 glassWindowTint = ${vector(glassWindowColor)};
  const vec4 glassPanes[] = vec4[](${panes.map(pane => vector(pane.slice(0, 4))).join(', ')});
  const float glassPaneDepths[] = float[](${panes.map(pane => pane[4].toFixed(5)).join(', ')});
  const vec4 glassLamps[] = vec4[](${lamps.map(vector).join(', ')});

  vec2 glassReflection(vec3 position, vec3 ray) {
    float window = 0.0;
    if (glassLight.x > 0.0 && ray.z > .02) {
      for (int i = 0; i < ${panes.length}; i++) {
        float distanceToPane = (glassPaneDepths[i] - position.z) / ray.z;
        if (distanceToPane <= 0.0) continue;
        vec2 hit = position.xy + distanceToPane * ray.xy;
        vec4 pane = glassPanes[i];
        float feather = min(.55, .095 + .045 * distanceToPane);
        vec2 lower = smoothstep(-feather, feather, hit - pane.xz);
        vec2 upper = smoothstep(-feather, feather, hit - pane.yw);
        vec2 covered = lower - upper;
        window += covered.x * covered.y;
      }
      if (ray.y < -.04) {
        float distanceToFloor = -position.y / ray.y;
        vec2 floorHit = position.xz + distanceToFloor * ray.xz;
        float edge = min(${floorWidth.toFixed(5)} - abs(floorHit.x), ${floorFront.toFixed(5)} - floorHit.y);
        float bounce = smoothstep(${(floorFront - 5.5).toFixed(5)}, ${(floorFront - 1).toFixed(5)}, floorHit.y) * smoothstep(0.0, .40, edge);
        window = max(window, .36 * bounce);
      }
    }
    float lamp = 0.0;
    if (glassLight.y > 0.0) {
      for (int i = 0; i < ${lamps.length}; i++) {
        vec3 offset = glassLamps[i].xyz - position;
        float distanceSquared = dot(offset, offset);
        if (distanceSquared > 45.0) continue;
        float along = dot(offset, ray);
        float miss = distanceSquared - along * along;
        float size = .30 + .075 * along;
        float spot = along > 0.0 ? 1.0 - smoothstep(0.0, size * size, miss) : 0.0;
        float azimuth = dot(offset.xz, ray.xz) * inversesqrt(max(.001, dot(offset.xz, offset.xz) * dot(ray.xz, ray.xz)));
        float sheen = smoothstep(.77, 1.0, azimuth);
        sheen = sheen * sheen / (1.0 + .18 * distanceSquared);
        float highlight = (.37 * spot + .15 * sheen) * glassLamps[i].w;
        lamp += (1.0 - lamp) * highlight;
      }
    }
    float windowWeight = .30 * min(1.0, window) * glassLight.x;
    return vec2(windowWeight, .72 * lamp * glassLight.y * (1.0 - windowWeight));
  }
`;

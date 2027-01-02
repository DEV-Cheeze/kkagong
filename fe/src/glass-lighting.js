import { cafeLampCandidatesShader, cafeLightGroups, ceilingLamps, room } from './cafe-lighting.js';
import { cafeLampVisibility } from './cafe-light-occlusion.js';
import { storefrontOpenings } from './cafe-map.js';
import { minFloorIncidence, minSunIncidence, sampleWindowSunlight, sunVisibilityAt } from './window-sunlight.js';

const panes = storefrontOpenings.map(({ left, right, bottom, top, z }) =>
  [left * room.widthScale, right * room.widthScale, bottom, top, room.frontZ + z]);
const lamps = ceilingLamps.map(({ source: [x, y, z], power, group }) => [x * room.widthScale, y, z, power, group]);
const floorWidth = room.halfWidth * room.widthScale;
const floorFront = room.frontZ;

export const glassWindowColor = [.81, .91, .97];
export const glassSunResponse = { shade: .26, scatter: .38, reflection: .60 };
export const glassFootLighting = { ambient: .163, lift: .78, tint: [.83, .94, 1], brightShade: .15 };
const pendantWarm = [1, .75, .55];
const white = [.97, .99, 1];
const glintFalloff = .20;
const glintReference = 1.56;
const glassFaceReflectance = .04;

export function glassLightLevels(levels, daylight, transmission, appearance, flash) {
  levels[0] = Math.min(1, Math.max(0, (daylight - .053) / .947) ** .65 * (.75 + .25 * transmission) + .65 * flash);
  levels[1] = Number(appearance.peak > 0);
}

export function glassLampProfiles(appearance) {
  return appearance.groups.map(({ strength, tone, color }) => {
    const tint = color ?? pendantWarm.map((channel, i) => channel + (white[i] - channel) * tone);
    return [...tint, 1 - Math.exp(-.45 * strength)];
  });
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

export function sampleGlassReflection(result, levels, profiles, x, y, z, rx, ry, rz, nx, ny, nz, incidence, liquid, occlusion) {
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
  let red = 0, green = 0, blue = 0;
  if (levels[1] > 0) {
    for (const [i, [lx, ly, lz, power, group]] of lamps.entries()) {
      const profile = profiles[group];
      if (profile[3] === 0) continue;
      const dx = lx - x, dy = ly - y, dz = lz - z;
      const distanceSquared = dx * dx + dy * dy + dz * dz;
      if (distanceSquared > 45) continue;
      const along = dx * rx + dy * ry + dz * rz;
      const miss = distanceSquared - along * along;
      const size = .30 + .075 * along;
      const spot = along > 0 ? 1 - smoothstep(0, size * size, miss) : 0;
      let sheen = 0;
      if (liquid) {
        // The broad highlight approximates the spread of light across a rippling surface.
        const azimuth = (dx * rx + dz * rz) / Math.sqrt(Math.max(.001, (dx * dx + dz * dz) * (rx * rx + rz * rz)));
        sheen = smoothstep(.77, 1, azimuth) ** 2 / (1 + .18 * distanceSquared);
      }
      const falloff = Math.min(1, glintReference / (1 + glintFalloff * distanceSquared))
        * (1 - smoothstep(30, 45, distanceSquared));
      const intensity = (.37 * spot + .15 * sheen) * power * profile[3] * falloff;
      if (intensity <= 0) continue;
      const visibility = cafeLampVisibility(occlusion, i, x, y, z, nx, ny, nz, true);
      const highlight = (1 - lamp) * intensity * visibility;
      lamp += highlight;
      red += highlight * profile[0]; green += highlight * profile[1]; blue += highlight * profile[2];
    }
  }
  const grazing = 1 - Math.min(1, Math.max(0, incidence));
  const reflectance = liquid ? 1 : glassFaceReflectance + (1 - glassFaceReflectance) * grazing ** 5;
  const windowWeight = .30 * Math.min(1, window) * levels[0];
  result[0] = windowWeight * reflectance;
  const scale = .72 * (1 - windowWeight) * reflectance;
  result[1] = lamp * scale;
  result[2] = red * scale; result[3] = green * scale; result[4] = blue * scale;
}

// Keep the reflected shapes and tints the same in the shader and the software renderer.
const vector = values => `vec${values.length}(${values.map(value => value.toFixed(5)).join(', ')})`;
export const glassReflectionShader = cafeLampCandidatesShader + `
  uniform vec2 glassLight;
  uniform vec4 glassProfiles[${cafeLightGroups.length}];
  const vec3 glassWindowTint = ${vector(glassWindowColor)};
  const vec4 glassPanes[] = vec4[](${panes.map(pane => vector(pane.slice(0, 4))).join(', ')});
  const float glassPaneDepths[] = float[](${panes.map(pane => pane[4].toFixed(5)).join(', ')});

  vec2 glassReflection(vec3 position, vec3 ray, vec3 normal, float incidence, bool liquid, out vec3 lampColor) {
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
    lampColor = vec3(0.0);
    if (glassLight.y > 0.0) {
      uint candidates = cafeLampCandidates(position).z & activeCafeLamps;
      while (candidates != 0u) {
        uint bit;
        int i = nextCafeLamp(candidates, bit);
        vec4 fixture = texelFetch(cafeLampGeometry, ivec2(4, i), 0);
        vec4 profile = glassProfiles[int(fixture.z)];
        if (profile.a <= 0.0) continue;
        vec4 source = texelFetch(cafeLampGeometry, ivec2(5, i), 0);
        vec3 offset = source.xyz - position;
        float distanceSquared = dot(offset, offset);
        if (distanceSquared > 45.0) continue;
        float along = dot(offset, ray);
        float miss = distanceSquared - along * along;
        float size = .30 + .075 * along;
        float spot = along > 0.0 ? 1.0 - smoothstep(0.0, size * size, miss) : 0.0;
        float sheen = 0.0;
        if (liquid) {
          float azimuth = dot(offset.xz, ray.xz) * inversesqrt(max(.001, dot(offset.xz, offset.xz) * dot(ray.xz, ray.xz)));
          sheen = smoothstep(.77, 1.0, azimuth);
          sheen = sheen * sheen / (1.0 + .18 * distanceSquared);
        }
        float falloff = min(1.0, ${glintReference} / (1.0 + ${glintFalloff} * distanceSquared))
          * (1.0 - smoothstep(30.0, 45.0, distanceSquared));
        float intensity = (.37 * spot + .15 * sheen) * source.w * profile.a * falloff;
        if (intensity <= 0.0) continue;
        float visibility = cafeLampVisibility(int(fixture.w), position, -offset, normal, true);
        float highlight = (1.0 - lamp) * intensity * visibility;
        lamp += highlight;
        lampColor += highlight * profile.rgb;
      }
    }
    float grazing = 1.0 - clamp(incidence, 0.0, 1.0);
    float reflectance = liquid ? 1.0 : mix(${glassFaceReflectance}, 1.0, pow(grazing, 5.0));
    float windowWeight = .30 * min(1.0, window) * glassLight.x;
    float scale = .72 * (1.0 - windowWeight) * reflectance;
    lampColor *= scale;
    return vec2(windowWeight * reflectance, lamp * scale);
  }
`;

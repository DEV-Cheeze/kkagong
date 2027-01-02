import { bakeryDisplay } from './cafe-counter-layout.js';
import { cafeLampOcclusionShader, cafeLampProjectors, cafeLampVisibility } from './cafe-light-occlusion.js';
import { DataTexture, FloatType, MathUtils, RGBAFormat, RGBAIntegerFormat, UnsignedIntType } from './vendor/three.module.min.js';

const baseCeilingHeight = 3.70;
export const ceilingFixtureRise = .46;
export const ceilingRise = .92;
export const room = {
  halfWidth: 4.65, frontZ: 6.55, backZ: -7.67, height: baseCeilingHeight + ceilingRise, widthScale: .88,
  rear: { left: 1.68, right: 4.19, depth: 1.86 }
};
export const cafeCeilingY = room.height - .015;
export const cafeStorefrontShell = {
  offset: .18,
  upperWall: { center: [0, 7.18, -.32], size: [9.63, 7.19, .65] },
  canopy: { center: [0, 3.337, -.07], size: [9.35, .237, .68] }
};
export const railsX = [-2.71, .69, 2.83];
export const railFrontZ = 5.865;
export const counterRailZ = room.backZ + .87;
export const railBackZ = counterRailZ + .09;
export const windowCeilingBeam = { z: room.frontZ - .29, depth: .66, bottom: 3.44 + ceilingFixtureRise };
export const windowRail = { left: -3.94, right: 3.94, z: room.frontZ - .38, mountY: windowCeilingBeam.bottom - .095 };
export const rearLampMount = [2.74, baseCeilingHeight + ceilingFixtureRise - .177, room.backZ - .72];
export const cafeLightGroups = [
  { id: 'left-rail', label: '왼쪽 레일' }, { id: 'center-rail', label: '가운데 레일' },
  { id: 'right-rail', label: '오른쪽 레일' }, { id: 'counter-rail', label: '카운터 레일' },
  { id: 'rear-lamp', label: '창고 전구' }, { id: 'drop-pendant', label: '물방울 펜던트', pendant: true },
  { id: 'globe-pendant', label: '구형 펜던트', pendant: true }, { id: 'window-rail', label: '창가 레일' }
];
export const cafeColorTemperature = { min: 2700, max: 6500, step: 100 };

const temperatureColors = [
  [2700, [1, .72, .46]], [4000, [1, .91, .79]],
  [5000, [.98, .98, 1]], [6500, [.74, .85, 1]]
];

export function cafeTemperatureColor(kelvin) {
  const next = temperatureColors.findIndex(([limit]) => kelvin <= limit);
  if (next <= 0) return temperatureColors[next === 0 ? 0 : temperatureColors.length - 1][1];
  const [lower, warm] = temperatureColors[next - 1];
  const [upper, cool] = temperatureColors[next];
  const blend = (kelvin - lower) / (upper - lower);
  return warm.map((value, i) => value + (cool[i] - value) * blend);
}

const leftWall = -room.halfWidth + .084;
const rightWall = room.halfWidth - .084;
const backWall = room.backZ + .084;
const focusHeights = [1.73, 2.09, 1.71, 1.55, 1.87, 1.52];
const floorFocus = [.05, .91, .33, 1.45, .29, 1.12];
const counterAisleFixtures = {
  1: { target: [-1.78, .038, -2.68], spread: .43 },
  2: { target: [-.55, .038, -1.01], spread: .40 },
  3: { target: [2.35, .038, -.22], spread: .40 },
  4: { target: [-1.17, .038, .08], spread: .34 }
};
const counterLampPower = .68;
const lightSpreadScale = 1.20;
export const pendantSpreadScale = 1.80;
const pendantSpreadSquared = pendantSpreadScale ** 2;

export const cafeTableCenters = {
  window: [-2.95, 3.06],
  wall: [-2.96, -.72],
  counter: [-3.42, -2.74],
  long: [2.99, -2.21],
  right: [3.04, 1.99],
  entry: [-.12, 5.11]
};

function besideTable(id, offsetX, offsetZ) {
  const [x, z] = cafeTableCenters[id];
  return [x + offsetX, .038, z + offsetZ];
}

const seatingRailAims = [
  { 1: besideTable('counter', 1.24, -.46), 2: besideTable('wall', 1.36, .55), 4: [-3.84, .038, 1.57] },
  { 5: besideTable('window', 2.05, -.52) },
  { 2: besideTable('long', -.77, 1.45), 4: besideTable('right', -1.34, .43) }
];
const windowRailAims = [
  besideTable('window', -.38, 1.60), besideTable('entry', -1.70, -.40),
  besideTable('entry', 1.60, .03), besideTable('right', .30, 1.67)
];

function spillCone(angle, scale) {
  // A cone's width on a receiving plane grows with the tangent of its angle.
  return 1 / (1 + (Math.tan(angle) * scale) ** 2);
}

function makeFixture(mount, target, power, spread, spreadScale = lightSpreadScale) {
  const axis = target.map((value, i) => value - mount[i]);
  const length = Math.hypot(...axis);
  const direction = axis.map(value => value / length);
  const source = mount.map((value, i) => value + direction[i] * .128 - (i === 1 ? .013 : 0));
  return {
    mount, source, direction, power, bounceCenter: target,
    inner: Math.cos(spread * .44) ** 2,
    outer: Math.cos(spread) ** 2,
    narrowSpill: spillCone(spread + .10, spreadScale),
    spill: spillCone(spread + .26, spreadScale),
    wideSpill: spillCone(spread + .36, spreadScale),
    reach: Math.max(3.2, length + 1.48) ** 2
  };
}

function counterPendant(pendant, source, power) {
  const [x, , z] = source;
  return {
    ...makeFixture(source, [x, 1.08, z + .13], power, .67, lightSpreadScale * pendantSpreadScale),
    mount: [x, cafeCeilingY, z], source, pendant, scatter: .72
  };
}

const railFixtures = railsX.map((x, row) =>
  [-5.07, -3.32, -1.67, .38, 2.27, 4.61].map((z, index) => {
    const at = z + row * .13;
    const mount = [x, 3.328 + ceilingFixtureRise, at];
    const seatingAim = seatingRailAims[row][index];
    if (seatingAim) return makeFixture(mount, seatingAim, row === 1 ? .84 : .98, .33);
    const sway = (index % 2 ? -.30 : .59) * (row === 2 ? -1 : 1);
    const aisle = row === 1 ? counterAisleFixtures[index] : undefined;
    const target = row === 1
      ? aisle?.target ?? [floorFocus[index], .038, at + .52]
      : [row === 0 ? leftWall : rightWall, focusHeights[index], at + sway];
    const power = row === 1 ? (index % 2 ? .43 : .51) : (index % 2 ? .65 : .91);
    return makeFixture(mount, target, power, row === 1 ? aisle?.spread ?? .34 : .34 + (index % 3) * .055);
  })
);
const fixtureGroups = [
  ...railFixtures,
  [-3.23, -1.41, .37, 2.14, 3.51].map((x, index) =>
    makeFixture([x, 3.230 + ceilingFixtureRise, counterRailZ], [x + (index % 2 ? -.19 : .15), index === 1 ? 2.01 : 1.91, backWall],
      index === 3 ? .57 : counterLampPower, .348)
  ),
  [makeFixture(rearLampMount, [2.71, 1.08, room.backZ - room.rear.depth + .36], .48, .45)],
  [counterPendant('drop', [bakeryDisplay.x, bakeryDisplay.y + bakeryDisplay.height + .65, bakeryDisplay.z + .16], .46)],
  [counterPendant('globe', [2.74, 2.80, -5.28], .43)],
  [-3.38, -1.13, 1.18, 3.40].map((x, index) =>
    makeFixture([x, windowRail.mountY, windowRail.z], windowRailAims[index], 1.15, index === 1 || index === 2 ? .32 : .40)
  )
];
export const ceilingLamps = fixtureGroups.flatMap((lamps, group) => lamps.map(lamp => ({ ...lamp, group })));
export const lampProjectors = cafeLampProjectors(ceilingLamps, room.widthScale);
export const lampOcclusionShader = cafeLampOcclusionShader();

export const worldLampBounds = {
  origin: [(-room.halfWidth - .055) * room.widthScale, -.035, room.backZ - room.rear.depth - .052],
  span: [(room.halfWidth + .055) * 2 * room.widthScale, room.height + .094, room.frontZ - room.backZ + room.rear.depth + .104]
};

export const cafeLightVolume = {
  min: worldLampBounds.origin,
  max: worldLampBounds.origin.map((value, i) => value + worldLampBounds.span[i])
};

export function withinCafeLightVolume(x, y, z) {
  const { min, max } = cafeLightVolume;
  return x >= min[0] && x <= max[0] && y >= min[1] && y <= max[1] && z >= min[2] && z <= max[2];
}

export const trackLightColor = {
  fill: [.022, .025, .027],
  warm: [.221, .171, .103],
  white: [.162, .162, .162],
  exteriorInfluence: .51
};
export const lampBounce = { exposure: 1.95, color: .48 };

export const lampHighlights = { knee: 1.3, headroom: 1.1 };

export function softenLampHighlights(intensity) {
  const { knee, headroom } = lampHighlights;
  const excess = Math.max(0, intensity - knee);
  return Math.min(intensity, knee) + headroom * excess / (headroom + excess);
}

export const lightningBounce = { tint: [.28, .35, .44], minimum: .39 };
const defaultIntensity = 100;
const maxIntensity = 250;
const cafeDefaultOutput = 80;
const referenceStrength = 3;
const maxBeamReachScale = 1.16;
const bounceRadius = { low: 3 * lightSpreadScale, normal: 4.06 * lightSpreadScale, high: 4.80 * lightSpreadScale };
const railBounceScale = 1.28;
const railBounceFalloff = .38;
const bounceFalloff = .59;
const { lerp, smoothstep } = MathUtils;
const pendantWarmTint = [.285, .158, .095];
const isRailGroup = group => cafeLightGroups[group].id.endsWith('-rail');
const bounceScale = group => isRailGroup(group) ? railBounceScale : cafeLightGroups[group].pendant ? pendantSpreadScale : 1;

export function cafeFlashStrength(strike) {
  return strike ? strike.strength * Math.min(1, 1.36 * strike.indoor) : 0;
}

export function readLampSettings(settings) {
  return {
    white: Number.isFinite(settings?.white) ? Math.max(0, Math.min(100, settings.white)) : 0,
    intensity: Number.isFinite(settings?.intensity) ? Math.max(0, Math.min(maxIntensity, settings.intensity)) : defaultIntensity,
    referenceStrength
  };
}

export function restoreLampSettings(settings) {
  const previous = settings?.intensity;
  if (settings?.referenceStrength === referenceStrength || !Number.isFinite(previous) || previous === defaultIntensity) {
    return readLampSettings(settings);
  }
  // Keep previously selected brightness levels close to their original output.
  const oldIntensity = Math.max(0, Math.min(300, previous));
  const step = 5;
  const intensity = oldIntensity === 0 ? 0 : Math.max(step, Math.round(oldIntensity / (referenceStrength * step)) * step);
  return readLampSettings({ white: settings.white, intensity });
}

function lampOutput(intensity) {
  const level = intensity / defaultIntensity;
  return {
    strength: level * referenceStrength,
    glowStrength: Math.min(1, level),
    glowScale: .60 + .40 * Math.sqrt(intensity / maxIntensity)
  };
}

export function lampAppearance(settings) {
  const { white, intensity } = readLampSettings(settings);
  const tone = white / 100;
  return {
    tone,
    ...lampOutput(intensity),
    tint: trackLightColor.warm.map((channel, i) => channel + (trackLightColor.white[i] - channel) * tone),
    pendantTint: pendantWarmTint.map((channel, i) => channel + (trackLightColor.white[i] - channel) * tone)
  };
}

export const defaultLampAppearance = lampAppearance();

export function readCafeLampSettings(settings, fallback) {
  return Object.fromEntries(cafeLightGroups.map(({ id, pendant }) => {
    const source = settings?.[id] ?? fallback;
    const { white, ...levels } = readLampSettings(source);
    const enabled = source?.enabled !== false;
    if (pendant) return [id, { ...levels, enabled, white }];
    const { min, max, step } = cafeColorTemperature;
    const kelvin = Number.isFinite(source?.temperature) ? source.temperature : lerp(min, max, white / 100);
    const temperature = MathUtils.clamp(Math.round(kelvin / step) * step, min, max);
    return [id, { ...levels, enabled, temperature }];
  }));
}

export function cafeLampAppearance(settings, fallback) {
  const saved = readCafeLampSettings(settings, fallback);
  const groups = cafeLightGroups.map(({ id, pendant }) => {
    const { intensity, enabled, white, temperature } = saved[id];
    // Keep the former 80% output at the default detent and retain the full range above it.
    const output = intensity <= defaultIntensity ? cafeDefaultOutput * intensity / defaultIntensity
      : lerp(cafeDefaultOutput, maxIntensity, (intensity - defaultIntensity) / (maxIntensity - defaultIntensity));
    const appearance = lampAppearance({ white, intensity: enabled ? output : 0 });
    if (pendant) return appearance;
    const color = cafeTemperatureColor(temperature);
    const luminance = .2126 * color[0] + .7152 * color[1] + .0722 * color[2];
    return { ...appearance, color, tint: color.map(channel => channel * .176 / luminance) };
  });
  return cafeLampField(groups);
}

export function cafeLampFade(target, strengths) {
  return cafeLampField(target.groups.map((group, index) => strengths[index] === undefined ? group : {
    ...group, ...lampOutput(strengths[index] * defaultIntensity / referenceStrength)
  }));
}

function cafeLampField(groups) {
  const peak = Math.max(...groups.map(group => group.strength));
  const profiles = groups.map((group, index) => {
    const tint = fixtureGroups[index][0].pendant ? group.pendantTint : group.tint;
    const level = peak ? group.strength / peak : 0;
    return [...tint.map(channel => channel * level), level];
  });
  const spreadProfiles = groups.map(({ strength }, index) => {
    // Use the circuit's own dimmer level so a brighter circuit cannot widen a dimmer one.
    const level = strength / referenceStrength;
    const aboveDefault = Math.max(0, level - 1);
    const dim = Math.min(1, level);
    const boost = aboveDefault / (maxIntensity / defaultIntensity - 1);
    const reach = lerp(.84, 1, dim) + (maxBeamReachScale - 1) * boost;
    const radius = (lerp(bounceRadius.low, bounceRadius.normal, dim)
      + (bounceRadius.high - bounceRadius.normal) * boost) * bounceScale(index);
    return [dim + boost, reach * reach, radius * radius, 1 / (1 + .29 * aboveDefault)];
  });
  return { groups, profiles, spreadProfiles, peak };
}

export const defaultCafeLampAppearance = cafeLampAppearance();

const lampMinDistanceSquared = .008;
const lampDistanceFalloff = .34;
const lampBeamGain = 2.2;
const lampSpillGain = .39;
const highOutputFringe = { start: 1.36, reduction: .22, inner: .36, outer: .83 };
const pendantDistanceFalloff = .72;
const lampRangeFade = .22;
const bouncePower = .30;
const upwardBounceStretch = .23;
const upwardBouncePower = .26;
const upwardBounceFalloff = .23;
const lowBounceHeight = 1.2;
const doorwayFeather = .24;
const doorwayBlend = .32;

function lampRangeWeight(distanceSquared, reach) {
  const edge = Math.max(0, 1 - distanceSquared / reach);
  return edge * smoothstep(edge, 0, lampRangeFade);
}

function lampFringeResponse(distanceRatio, reduction) {
  return 1 - reduction * smoothstep(distanceRatio, highOutputFringe.inner, highOutputFringe.outer);
}

function lampContribution(lamp, dx, dy, dz, d2, spreadLevel, rangeScale, coreResponse, fringeReduction) {
  const reach = lamp.reach * rangeScale;
  const scatter = lamp.scatter ?? 0;
  const diffuseDistance = scatter ? d2 / pendantSpreadSquared : d2;
  if (diffuseDistance >= reach) return 0;
  const forward = dx * lamp.direction[0] + dy * lamp.direction[1] + dz * lamp.direction[2];
  const cone = forward > 0 && d2 >= lampMinDistanceSquared ? forward * forward / d2 : 0;
  const spillEdge = spreadLevel <= 1 ? lerp(lamp.narrowSpill, lamp.spill, spreadLevel)
    : lerp(lamp.spill, lamp.wideSpill, spreadLevel - 1);
  if (cone <= spillEdge && scatter === 0) return 0;
  const core = smoothstep(cone, lamp.outer, lamp.inner);
  const spill = lampSpillGain * (1 - fringeReduction) * smoothstep(cone, spillEdge, lamp.outer);
  const beam = lampBeamGain * (core * coreResponse + (1 - core) * spill) * (1 - scatter) / (1 + d2 * lampDistanceFalloff);
  const diffuse = scatter * lampFringeResponse(diffuseDistance / reach, fringeReduction)
    / (1 + diffuseDistance * pendantDistanceFalloff);
  return lamp.power * (beam * lampRangeWeight(d2, reach) + diffuse * lampRangeWeight(diffuseDistance, reach));
}

// Use the largest reach of each fixture so the same slices work at every dimmer setting.
const lampSliceDepth = 2;
const lampsBySlice = Array.from({ length: Math.ceil(worldLampBounds.span[2] / lampSliceDepth) }, (_, index) => {
  const start = worldLampBounds.origin[2] + index * lampSliceDepth;
  return ceilingLamps.map((lamp, index) => ({ lamp, index })).filter(({ lamp }) => {
    const spread = lamp.pendant ? pendantSpreadScale : 1;
    const reach = maxBeamReachScale * Math.sqrt(lamp.reach) * spread;
    const bounceReach = bounceRadius.high * bounceScale(lamp.group);
    const z = lamp.source[2], bounceZ = lamp.bounceCenter[2];
    return (z + reach >= start && z - reach <= start + lampSliceDepth)
      || (bounceZ + bounceReach >= start && bounceZ - bounceReach <= start + lampSliceDepth);
  });
});
export function sampleCafeLampLight(result, x, y, z, nx, ny, nz, { profiles, spreadProfiles }, occlusion, bounce) {
  const slice = Math.floor((z - worldLampBounds.origin[2]) / lampSliceDepth);
  const lamps = lampsBySlice[Math.max(0, Math.min(slice, lampsBySlice.length - 1))];
  const localX = x / room.widthScale;
  const hasNormal = nx !== 0 || ny !== 0 || nz !== 0;
  let r = 0, g = 0, b = 0, flux = 0;
  let bounceR = 0, bounceG = 0, bounceB = 0, bounceFlux = 0;
  for (const { lamp, index } of lamps) {
    const profile = profiles[lamp.group];
    if (!profile[3]) continue;
    const [spreadLevel, rangeScale, bounceRadiusSquared, coreResponse] = spreadProfiles[lamp.group];
    const fringeReduction = highOutputFringe.reduction * smoothstep(spreadLevel, highOutputFringe.start, 2);
    if (bounce) {
      const [bx, by, bz] = lamp.bounceCenter;
      const dx = x - bx * room.widthScale, dy = y - by, dz = z - bz;
      const distance = dx * dx + dy * dy + dz * dz;
      // Diffuse light from the lit floor, tables and walls reaches the ceiling, while still losing energy with distance.
      const spread = dx * dx + dz * dz + dy * dy * (dy > 0 ? upwardBounceStretch : 1);
      if (spread < bounceRadiusSquared) {
        const crossing = (z - room.backZ) * (bz < room.backZ ? 1 : -1);
        const crossingWeight = smoothstep(crossing, -doorwayBlend, doorwayBlend);
        const intercept = Math.abs(dz) > .0001 ? MathUtils.clamp((room.backZ - bz) / dz, 0, 1) : 1;
        const doorwayX = bx + (localX - bx) * intercept;
        const doorEdge = Math.min(doorwayX - room.rear.left, room.rear.right - doorwayX);
        // Let diffuse light fill the whole opening and feather its spill past the jamb.
        const doorway = 1 - crossingWeight * (1 - smoothstep(doorEdge, -doorwayFeather, 0));
        if (doorway > 0) {
          const edge = 1 - spread / bounceRadiusSquared;
          const falloff = isRailGroup(lamp.group) ? railBounceFalloff : bounceFalloff;
          let reflected = bouncePower * edge * edge / (1 + distance * falloff);
          if (by <= lowBounceHeight && dy > 0 && hasNormal) {
            const inverseDistance = 1 / Math.max(.03, Math.sqrt(distance));
            const outgoing = dy * inverseDistance;
            const incoming = Math.max(0, -(nx * dx + ny * dy + nz * dz) * inverseDistance);
            reflected += upwardBouncePower * edge * outgoing * incoming / (1 + distance * upwardBounceFalloff);
          }
          reflected *= lamp.power * doorway * lampFringeResponse(spread / bounceRadiusSquared, fringeReduction);
          bounceR += reflected * profile[0]; bounceG += reflected * profile[1];
          bounceB += reflected * profile[2]; bounceFlux += reflected * profile[3];
        }
      }
    }
    const dx = localX - lamp.source[0], dy = y - lamp.source[1], dz = z - lamp.source[2];
    const d2 = dx * dx + dy * dy + dz * dz;
    let contribution = lampContribution(lamp, dx, dy, dz, d2, spreadLevel, rangeScale, coreResponse, fringeReduction);
    if (contribution <= 0) continue;
    if (hasNormal) {
      const rx = dx * room.widthScale;
      const incidence = -(nx * rx + ny * dy + nz * dz) / Math.max(.001, Math.sqrt(rx * rx + dy * dy + dz * dz));
      contribution *= smoothstep(incidence, -.02, .35);
      if (contribution <= 0) continue;
    }
    contribution *= cafeLampVisibility(occlusion, index, x, y, z, nx, ny, nz);
    r += contribution * profile[0]; g += contribution * profile[1];
    b += contribution * profile[2]; flux += contribution * profile[3];
  }
  const divisor = Math.max(1, flux);
  result[0] = r / divisor; result[1] = g / divisor; result[2] = b / divisor;
  result[3] = Math.min(1, flux);
  if (bounce) {
    bounce[0] = bounceR; bounce[1] = bounceG; bounce[2] = bounceB; bounce[3] = bounceFlux;
  }
}

const lightCellSize = .5;
const lightCellCounts = worldLampBounds.span.map(span => Math.ceil(span / lightCellSize));
const [lightCellsX, lightCellsY, lightCellsZ] = lightCellCounts;
const allLampBits = (2 ** ceilingLamps.length - 1) >>> 0;
const lampTexels = 6;

function distanceToInterval(value, lo, hi) {
  return Math.max(0, lo - value, value - hi);
}

export function createCafeLampTextures() {
  // Use the same precision as the shader literals these texels replace.
  const fixtures = Float32Array.from(ceilingLamps.flatMap((lamp, i) => {
    const { first, omnidirectional } = lampProjectors.sources[i];
    const [x, y, z] = lamp.source;
    return [
      ...lamp.source, lamp.power,
      ...lamp.direction, lamp.reach,
      ...lamp.bounceCenter, isRailGroup(lamp.group) ? railBounceFalloff : bounceFalloff,
      lamp.narrowSpill, lamp.spill, lamp.wideSpill, lamp.scatter ?? 0,
      lamp.outer, lamp.inner, lamp.group, omnidirectional ? -first - 1 : first,
      ...[x * room.widthScale, y, z, lamp.power].map(value => Number(value.toFixed(5)))
    ];
  }), value => Number(value.toFixed(6)));
  const geometry = new DataTexture(fixtures, lampTexels, ceilingLamps.length, RGBAFormat, FloatType);
  const cellCount = lightCellsX * lightCellsY * lightCellsZ;
  const masks = new Uint32Array(4 * cellCount * 2);
  const limited = defaultCafeLampAppearance.spreadProfiles;
  const [originX, originY, originZ] = worldLampBounds.origin;
  const widthScale = room.widthScale;
  const paddedSize = lightCellSize + .010;
  const lights = ceilingLamps.map((lamp, i) => {
    const shape = limited[lamp.group];
    const scatterScale = lamp.scatter ? pendantSpreadSquared : 1;
    return {
      ...lamp, bit: 1 << i, sourceX: lamp.source[0] * widthScale, bounceX: lamp.bounceCenter[0] * widthScale,
      maxReach: lamp.reach * maxBeamReachScale ** 2 * scatterScale,
      defaultReach: lamp.reach * shape[1] * scatterScale,
      defaultSpill: lerp(lamp.narrowSpill, lamp.spill, shape[0]),
      maxBounce: (bounceRadius.high * bounceScale(lamp.group)) ** 2,
      defaultBounce: shape[2]
    };
  });
  // Overlap the cells slightly to cover shader rounding at their boundaries.
  for (let z = 0; z < lightCellsZ; z++) {
    const minZ = originZ + z * lightCellSize - .005;
    const maxZ = minZ + paddedSize;
    for (let y = 0; y < lightCellsY; y++) {
      const minY = originY + y * lightCellSize - .005;
      const maxY = minY + paddedSize;
      for (let x = 0; x < lightCellsX; x++) {
        const minX = originX + x * lightCellSize - .005;
        const maxX = minX + paddedSize;
        const at = 4 * ((z * lightCellsY + y) * lightCellsX + x);
        for (const lamp of lights) {
          const { bit } = lamp;
          const [sx, sy, sz] = lamp.source;
          const wx = distanceToInterval(lamp.sourceX, minX, maxX);
          const dy = distanceToInterval(sy, minY, maxY);
          const dz = distanceToInterval(sz, minZ, maxZ);
          const dx = wx / widthScale;
          const d2 = dx * dx + dy * dy + dz * dz;
          if (d2 <= lamp.maxReach + .005) {
            const [tx, ty, tz] = lamp.direction;
            const forward = tx * ((tx > 0 ? maxX : minX) / widthScale - sx)
              + ty * ((ty > 0 ? maxY : minY) - sy) + tz * ((tz > 0 ? maxZ : minZ) - sz);
            // The furthest projection and closest point give a conservative cone bound.
            const cone = forward > -.001 ? forward * forward + .005 : -1;
            if (lamp.scatter || cone >= lamp.wideSpill * d2) masks[at] |= bit;
            if (d2 <= lamp.defaultReach + .005 && (lamp.scatter || cone >= lamp.defaultSpill * d2)) {
              masks[at + 4 * cellCount] |= bit;
            }
          }
          const [, by, bz] = lamp.bounceCenter;
          const ux = distanceToInterval(lamp.bounceX, minX, maxX);
          const uy = distanceToInterval(by, minY, maxY);
          const uz = distanceToInterval(bz, minZ, maxZ);
          const spread = ux * ux + uz * uz + uy * uy * (minY > by ? upwardBounceStretch : 1);
          if (spread <= lamp.maxBounce + .005) masks[at + 1] |= bit;
          if (spread <= lamp.defaultBounce + .005) masks[at + 4 * cellCount + 1] |= bit;
          if (wx * wx + dy * dy + dz * dz <= 45.005) masks[at + 2] |= bit;
        }
        masks[at + 4 * cellCount + 2] = masks[at + 2];
      }
    }
  }
  const cells = new DataTexture(masks, lightCellsX, lightCellsY * lightCellsZ * 2, RGBAIntegerFormat, UnsignedIntType);
  geometry.needsUpdate = cells.needsUpdate = true;
  return { geometry, cells };
}

export function activeCafeLampMask(appearance) {
  return ceilingLamps.reduce((mask, { group }, i) => appearance.profiles[group][3] > 0 ? mask | (1 << i) : mask, 0);
}

export const cafeLampCandidatesShader = `
  uniform sampler2D cafeLampGeometry;
  uniform highp usampler2D cafeLampCells;
  uniform highp uint activeCafeLamps;
  uniform int cafeLampCellBand;

  uvec3 cafeLampCandidates(vec3 world) {
    ivec3 cell = ivec3(floor((world - vec3(${worldLampBounds.origin.join(', ')})) / ${lightCellSize.toFixed(1)}));
    if (any(lessThan(cell, ivec3(0))) || any(greaterThanEqual(cell, ivec3(${lightCellCounts.join(', ')})))) {
      return uvec3(${allLampBits}u);
    }
    int row = cell.y + cell.z * ${lightCellsY} + cafeLampCellBand * ${lightCellsY * lightCellsZ};
    return texelFetch(cafeLampCells, ivec2(cell.x, row), 0).xyz;
  }

  int nextCafeLamp(inout uint lamps, out uint bit) {
    // Enumerate in fixture order to preserve the original accumulation order.
    bit = lamps & (0u - lamps);
    lamps ^= bit;
    return int(log2(float(bit)) + .5);
  }
`;

export const cafeLampLightShader = lampOcclusionShader + cafeLampCandidatesShader + `
  uniform vec4 lampProfiles[${cafeLightGroups.length}];
  uniform vec4 lampSpreadProfiles[${cafeLightGroups.length}];

  float lampRangeWeight(float distanceSquared, float reach) {
    float edge = max(0.0, 1.0 - distanceSquared / reach);
    return edge * smoothstep(0.0, ${lampRangeFade}, edge);
  }

  float lampFringeResponse(float distanceRatio, float reduction) {
    if (reduction <= 0.0) return 1.0;
    return 1.0 - reduction * smoothstep(${highOutputFringe.inner}, ${highOutputFringe.outer}, distanceRatio);
  }

  vec4 sampleCafeLampLight(vec3 world, vec3 normal, bool includeBounce, out vec4 bounce,
      vec3 woodView, out vec3 woodSpecular) {
    vec3 point = vec3(world.x / ${room.widthScale}, world.yz);
    vec4 flux = vec4(0.0);
    bounce = vec4(0.0);
    woodSpecular = vec3(0.0);
    float woodFacing = dot(normal, woodView);
    float woodGrazing = woodFacing > 0.0 ? .23 + .37 * pow(1.0 - min(woodFacing, 1.0), 5.0) : 0.0;
    bool hasNormal = dot(normal, normal) > .5;
    uvec3 candidates = cafeLampCandidates(world);
    uint lamps = activeCafeLamps & (candidates.x | (includeBounce ? candidates.y : 0u));
    while (lamps != 0u) {
      uint bit;
      int i = nextCafeLamp(lamps, bit);
      vec4 source = texelFetch(cafeLampGeometry, ivec2(0, i), 0);
      vec4 coreCone = texelFetch(cafeLampGeometry, ivec2(4, i), 0);
      int group = int(coreCone.z);
      vec4 profile = lampProfiles[group];
      vec4 shape = lampSpreadProfiles[group];
      float fringeReduction = ${highOutputFringe.reduction} * smoothstep(${highOutputFringe.start}, 2.0, shape.x);
      if (includeBounce && (candidates.y & bit) != 0u) {
        vec4 bounced = texelFetch(cafeLampGeometry, ivec2(2, i), 0);
        vec3 bounceCenter = bounced.xyz;
        vec3 delta = point - bounceCenter;
        delta.x *= ${room.widthScale};
        float distance = dot(delta, delta);
        float spread = dot(delta.xz, delta.xz) + delta.y * delta.y * (delta.y > 0.0 ? ${upwardBounceStretch} : 1.0);
        if (spread < shape.z) {
          float crossing = (point.z - ${room.backZ}) * (bounceCenter.z < ${room.backZ} ? 1.0 : -1.0);
          float doorway = 1.0;
          if (crossing > -${doorwayBlend}) {
            float crossingWeight = smoothstep(-${doorwayBlend}, ${doorwayBlend}, crossing);
            float intercept = abs(delta.z) > .0001 ? clamp((${room.backZ} - bounceCenter.z) / delta.z, 0.0, 1.0) : 1.0;
            float doorwayX = mix(bounceCenter.x, point.x, intercept);
            float doorEdge = min(doorwayX - ${room.rear.left}, ${room.rear.right} - doorwayX);
            doorway = mix(1.0, smoothstep(-${doorwayFeather}, 0.0, doorEdge), crossingWeight);
          }
          float edge = 1.0 - spread / shape.z;
          float reflected = ${bouncePower} * edge * edge / (1.0 + distance * bounced.w);
          if (bounceCenter.y <= ${lowBounceHeight} && delta.y > 0.0 && hasNormal) {
            float inverseDistance = 1.0 / max(.03, sqrt(distance));
            float outgoing = delta.y * inverseDistance;
            float incoming = max(0.0, -dot(normal, delta) * inverseDistance);
            reflected += ${upwardBouncePower} * edge * outgoing * incoming / (1.0 + distance * ${upwardBounceFalloff});
          }
          bounce += profile * (reflected * source.w * doorway * lampFringeResponse(spread / shape.z, fringeReduction));
        }
      }
      if ((candidates.x & bit) == 0u) continue;
      vec4 aim = texelFetch(cafeLampGeometry, ivec2(1, i), 0);
      vec4 spillCone = texelFetch(cafeLampGeometry, ivec2(3, i), 0);
      float scatter = spillCone.w;
      vec3 offset = point - source.xyz;
      float d2 = dot(offset, offset);
      float reach = aim.w * shape.y;
      float diffuseDistance = scatter > 0.0 ? d2 / ${pendantSpreadSquared} : d2;
      if (diffuseDistance >= reach) continue;
      float forward = dot(offset, aim.xyz);
      float cone = forward > 0.0 && d2 >= ${lampMinDistanceSquared} ? forward * forward / d2 : 0.0;
      float spillEdge = shape.x <= 1.0 ? mix(spillCone.x, spillCone.y, shape.x)
        : mix(spillCone.y, spillCone.z, shape.x - 1.0);
      if (cone <= spillEdge && scatter == 0.0) continue;
      vec3 ray = vec3(offset.x * ${room.widthScale}, offset.yz);
      float facing = hasNormal ? smoothstep(-.02, .35, -dot(normal, ray) / max(.001, length(ray))) : 1.0;
      if (facing <= 0.0) continue;
      float core = smoothstep(coreCone.x, coreCone.y, cone);
      float spill = ${lampSpillGain} * (1.0 - fringeReduction) * smoothstep(spillEdge, coreCone.x, cone);
      float beam = ${lampBeamGain} * (core * shape.w + (1.0 - core) * spill) * (1.0 - scatter) / (1.0 + d2 * ${lampDistanceFalloff});
      float fluxAtDistance = beam * lampRangeWeight(d2, reach);
      if (scatter > 0.0) {
        float diffuse = scatter * lampFringeResponse(diffuseDistance / reach, fringeReduction)
          / (1.0 + diffuseDistance * ${pendantDistanceFalloff});
        fluxAtDistance += diffuse * lampRangeWeight(diffuseDistance, reach);
      }
      if (fluxAtDistance <= 0.0) continue;
      float visibility = cafeLampVisibility(int(coreCone.w), world, ray, normal, false);
      float contribution = fluxAtDistance * source.w * facing * visibility;
      flux += profile * contribution;
      if (woodFacing > 0.0) {
        vec3 halfVector = normalize(woodView - normalize(ray));
        float satinLobe = pow(max(0.0, dot(normal, halfVector)), 16.0);
        woodSpecular += profile.rgb * contribution * satinLobe * woodGrazing;
      }
    }
    return flux / max(1.0, flux.a);
  }

`;

export function lampGain(daylightStrength) {
  return 1.35 + (1 - daylightStrength) * .22;
}

export function roomExposure(daylight, flash) {
  return 1 - (1 - daylight) * (1 - .88 * flash);
}

export function cafeContactShadowStrength(daylight, lampStrength, flash) {
  const fill = .15 * daylight + .075 * Math.sqrt(lampStrength) + .22 * flash;
  return Math.max(.66, 1.10 - fill);
}

export const ceilingRise = .46;
export const room = {
  halfWidth: 4.65, frontZ: 6.55, backZ: -7.67, height: 3.70 + ceilingRise, widthScale: .88,
  rear: { left: 1.68, right: 4.19, depth: 1.86, height: 2.85 }
};
export const cafeStorefrontShell = {
  offset: .18,
  upperWall: { center: [0, 7.18, -.32], size: [9.63, 7.19, .65] },
  canopy: { center: [0, 3.337, -.07], size: [9.35, .237, .68] }
};
export const railsX = [-2.71, .69, 2.83];
export const counterRailZ = room.backZ + .87;
export const rearLampMount = [2.74, room.rear.height - .177, room.backZ - .72];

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

export const cafeTableCenters = {
  window: [-2.95, 3.06],
  wall: [-2.96, -.72],
  counter: [-3.42, -2.74],
  long: [2.99, -2.21],
  right: [3.04, 1.99],
  entry: [-.12, 5.11]
};

// Aim the existing rails beside the tables and along the counter aisle.
function besideTable(id, offsetX, offsetZ) {
  const [x, z] = cafeTableCenters[id];
  return [x + offsetX, .038, z + offsetZ];
}

const seatingRailAims = [
  { 1: besideTable('counter', 1.24, -.46), 2: besideTable('wall', 1.36, .55), 4: [-3.84, .038, 1.57] },
  { 5: besideTable('window', 2.05, -.52) },
  { 2: besideTable('long', -.77, 1.45), 4: besideTable('right', -1.34, .43) }
];

function makeFixture(mount, target, power, spread) {
  const axis = target.map((value, i) => value - mount[i]);
  const length = Math.hypot(...axis);
  const direction = axis.map(value => value / length);
  const source = mount.map((value, i) => value + direction[i] * .128 - (i === 1 ? .013 : 0));
  return {
    mount, source, direction, power,
    inner: Math.cos(spread * .44) ** 2,
    outer: Math.cos(spread) ** 2,
    reach: Math.max(3.2, length + 1.48) ** 2
  };
}

export const ceilingLamps = railsX.flatMap((x, row) =>
  [-5.07, -3.32, -1.67, .38, 2.27, 4.61].map((z, index) => {
    const at = z + row * .13;
    const mount = [x, 3.328 + ceilingRise, at];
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
).concat(
  [-3.23, -1.41, .37, 2.14, 3.51].map((x, index) =>
    makeFixture([x, 3.230 + ceilingRise, counterRailZ], [x + (index % 2 ? -.19 : .15), index === 1 ? 2.01 : 1.91, backWall],
      index === 3 ? .57 : .68, .348)
  ),
  makeFixture(rearLampMount, [2.71, 1.08, room.backZ - room.rear.depth + .36], .48, .45)
);

export const lampGrid = {
  origin: [-room.halfWidth - .055, -.035, room.backZ - room.rear.depth - .052],
  span: [(room.halfWidth + .055) * 2, room.height + .094, room.frontZ - room.backZ + room.rear.depth + .104],
  size: [56, 27, 96]
};
export const worldLampBounds = {
  origin: lampGrid.origin.map((value, i) => i === 0 ? value * room.widthScale : value),
  span: lampGrid.span.map((value, i) => i === 0 ? value * room.widthScale : value)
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
  amber: [.265, .119, -.063],
  white: [.162, .162, .162],
  exteriorInfluence: .51
};

export const lightningBounce = { tint: [.28, .35, .44], minimum: .39 };
const defaultIntensity = 100;
const maxIntensity = 250;
const referenceStrength = 3;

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

export function lampAppearance(settings) {
  const { white, intensity } = readLampSettings(settings);
  const tone = white / 100;
  const level = intensity / defaultIntensity;
  return {
    tone,
    strength: level * referenceStrength,
    glowStrength: Math.min(1, level),
    glowScale: .60 + .40 * Math.sqrt(intensity / maxIntensity),
    tint: trackLightColor.amber.map((channel, i) => channel + (trackLightColor.white[i] - channel) * tone)
  };
}

export const defaultLampAppearance = lampAppearance();

const lampMinDistanceSquared = .008;
const lampDistanceFalloff = .075;
const lampRangeFade = .22;

function lampContribution(lamp, dx, dy, dz, softRange = false) {
  const d2 = dx * dx + dy * dy + dz * dz;
  if (d2 < lampMinDistanceSquared || d2 >= lamp.reach) return 0;
  const forward = dx * lamp.direction[0] + dy * lamp.direction[1] + dz * lamp.direction[2];
  if (forward <= 0) return 0;
  const cone = forward * forward / d2;
  if (cone <= lamp.outer) return 0;
  const t = Math.min(1, (cone - lamp.outer) / (lamp.inner - lamp.outer));
  let edge = 1 - d2 / lamp.reach;
  if (softRange && edge < lampRangeFade) {
    const fade = edge / lampRangeFade;
    edge *= fade * fade * (3 - 2 * fade);
  }
  return t * t * (3 - 2 * t) * lamp.power * edge / (1 + d2 * lampDistanceFalloff);
}

let field;

export function getLampField() {
  if (field) return field;
  const { origin, span, size } = lampGrid;
  const [nx, ny, nz] = size;
  field = new Uint8Array(nx * ny * nz);
  for (let iz = 0; iz < nz; iz++) {
    const z = origin[2] + span[2] * (iz + .5) / nz;
    for (let iy = 0; iy < ny; iy++) {
      const y = origin[1] + span[1] * (iy + .5) / ny;
      for (let ix = 0; ix < nx; ix++) {
        const x = origin[0] + span[0] * (ix + .5) / nx;
        let flux = 0;
        for (const lamp of ceilingLamps) {
          const dx = x - lamp.source[0];
          const dy = y - lamp.source[1];
          const dz = z - lamp.source[2];
          if (dy > .06 || Math.abs(dz) > 4.1) continue;
          flux += lampContribution(lamp, dx, dy, dz);
        }
        field[(iz * ny + iy) * nx + ix] = Math.round(Math.min(1, flux) * 255);
      }
    }
  }
  return field;
}

function gridCoordinate(value, size) {
  return Math.max(0, Math.min(size - 1, value * size - .5));
}

export function sampleLampField(u, v, w, values = getLampField()) {
  const [nx, ny, nz] = lampGrid.size;
  const x = gridCoordinate(u, nx);
  const y = gridCoordinate(v, ny);
  const z = gridCoordinate(w, nz);
  const ix = Math.floor(x);
  const iy = Math.floor(y);
  const iz = Math.floor(z);
  const row = nx * ny;
  const a = (iz * ny + iy) * nx + ix;
  const dx = Number(ix < nx - 1);
  const dy = iy < ny - 1 ? nx : 0;
  const dz = iz < nz - 1 ? row : 0;
  const t = x - ix;
  const s = y - iy;
  const p = z - iz;
  const lowerA = values[a] + (values[a + dx] - values[a]) * t;
  const lowerB = values[a + dy] + (values[a + dy + dx] - values[a + dy]) * t;
  const upperA = values[a + dz] + (values[a + dz + dx] - values[a + dz]) * t;
  const upperB = values[a + dz + dy] + (values[a + dz + dy + dx] - values[a + dz + dy]) * t;
  const lower = lowerA + (lowerB - lowerA) * s;
  const upper = upperA + (upperB - upperA) * s;
  return (lower + (upper - lower) * p) / 255;
}

// Limit CPU work in each slice by the largest possible reach of each fixture.
const plasterSliceDepth = 2;
const plasterLampSlices = Array.from({ length: Math.ceil(lampGrid.span[2] / plasterSliceDepth) }, (_, index) => {
  const start = lampGrid.origin[2] + index * plasterSliceDepth;
  return ceilingLamps.filter(lamp => {
    const reach = Math.sqrt(lamp.reach);
    return lamp.source[2] + reach >= start && lamp.source[2] - reach <= start + plasterSliceDepth;
  });
});

export function samplePlasterLight(x, y, z) {
  const slice = Math.floor((z - lampGrid.origin[2]) / plasterSliceDepth);
  const lamps = plasterLampSlices[Math.max(0, Math.min(slice, plasterLampSlices.length - 1))];
  const localX = x / room.widthScale;
  let flux = 0;
  for (const lamp of lamps) {
    flux += lampContribution(lamp, localX - lamp.source[0], y - lamp.source[1], z - lamp.source[2], true);
  }
  return Math.min(1, flux);
}

const packLamp = values => `vec${values.length}(${values.map(value => value.toFixed(6)).join(', ')})`;
export const plasterLightShader = `
  const vec4 plasterLampSources[] = vec4[](${ceilingLamps.map(lamp => packLamp([...lamp.source, lamp.power]))});
  const vec4 plasterLampDirections[] = vec4[](${ceilingLamps.map(lamp => packLamp([...lamp.direction, lamp.reach]))});
  const vec2 plasterLampCones[] = vec2[](${ceilingLamps.map(lamp => packLamp([lamp.outer, lamp.inner]))});

  float samplePlasterLight(vec3 world) {
    vec3 point = vec3(world.x / ${room.widthScale}, world.yz);
    float flux = 0.0;
    for (int i = 0; i < ${ceilingLamps.length}; i++) {
      vec3 offset = point - plasterLampSources[i].xyz;
      float d2 = dot(offset, offset);
      float reach = plasterLampDirections[i].w;
      if (d2 < ${lampMinDistanceSquared} || d2 >= reach) continue;
      float forward = dot(offset, plasterLampDirections[i].xyz);
      if (forward <= 0.0) continue;
      float cone = forward * forward / d2;
      vec2 limits = plasterLampCones[i];
      if (cone <= limits.x) continue;
      float edge = 1.0 - d2 / reach;
      float beam = smoothstep(limits.x, limits.y, cone);
      float fade = edge * smoothstep(0.0, ${lampRangeFade}, edge);
      flux += beam * plasterLampSources[i].w * fade / (1.0 + d2 * ${lampDistanceFalloff});
    }
    return min(1.0, flux);
  }
`;

export function lampGain(daylightStrength, perspective) {
  return perspective ? 1.36 + (1 - daylightStrength) * .51 : 1.04;
}

export function roomExposure(daylight, lampStrength, flash) {
  const darkness = (1 - daylight) * Math.exp(-2.22 * lampStrength);
  return 1 - darkness * (1 - .88 * flash);
}

export function cafeContactShadowStrength(daylight, lampStrength, flash) {
  const fill = .15 * daylight + .075 * Math.sqrt(lampStrength) + .22 * flash;
  return Math.max(.66, 1.10 - fill);
}

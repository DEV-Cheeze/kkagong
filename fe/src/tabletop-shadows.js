import * as THREE from './vendor/three.module.min.js';
import { ceilingLamps, room } from './cafe-lighting.js';
import { blurShadowTile, captureCasters, createCasterCapture, rasterizeShadowTile } from './shadow-raster.js';
import { moonExposure, sampleWindowSunlight } from './window-sunlight.js';

const size = 128;
export const tabletopShadowLimit = 8;
const atlasWidth = size * tabletopShadowLimit;
const heightTolerance = .008;
export const tabletopAmbient = .112;
export const tabletopShadowTint = [1, .95, .88];
const { clamp, lerp, smoothstep } = THREE.MathUtils;
const cafeLights = ceilingLamps.map(({ source, direction, power, reach, outer, inner, group }) => ({
  source: [source[0] * room.widthScale, source[1], source[2]],
  direction: new THREE.Vector3(direction[0] * room.widthScale, direction[1], direction[2]).normalize().toArray(),
  power, reach, outer, inner, group
}));

function roomTableLights(lights) {
  return lights.filter(light => light.intensity > 0).map(light => {
    const source = light.getWorldPosition(new THREE.Vector3());
    const direction = light.isSpotLight
      ? light.target.getWorldPosition(new THREE.Vector3()).sub(source).normalize().toArray() : null;
    return {
      source: source.toArray(), direction,
      power: .54 * light.intensity, reach: (light.distance || 6) ** 2,
      outer: Math.cos(light.angle ?? Math.PI / 2) ** 2,
      inner: Math.cos((light.angle ?? Math.PI / 2) * .53) ** 2
    };
  });
}

function shadowDirection(table, models, lights, lampLevel, sun, transmission, sample) {
  let sunPower = 0;
  if (sun && sun.amount > .004) {
    for (const { position } of models) {
      if (sampleWindowSunlight(sun, position.x, table.y + .055, position.z, sample)) {
        sunPower = Math.max(sunPower, sample.light);
      }
    }
    sunPower *= transmission * (sun.moonlit ? moonExposure.gain : 1);
  }
  let flux = sunPower;
  let slopeX = 0, slopeZ = 0;
  if (sunPower > 0) {
    const [x, y, z] = sun.direction;
    slopeX = sunPower * x / Math.max(.26, y);
    slopeZ = sunPower * z / Math.max(.26, y);
  }
  for (const { source, direction, power, reach, outer, inner } of lights) {
    const dx = source[0] - table.x, dy = source[1] - table.y, dz = source[2] - table.z;
    const d2 = dx * dx + dy * dy + dz * dz;
    if (dy < .17 || d2 >= reach) continue;
    let beam = 1;
    if (direction) {
      const facing = Math.max(0, -(dx * direction[0] + dy * direction[1] + dz * direction[2]));
      beam = smoothstep(facing * facing / d2, outer, inner);
    }
    const intensity = lampLevel * beam * power * (1 - d2 / reach) / (1 + .11 * d2);
    flux += intensity;
    slopeX += intensity * dx / dy;
    slopeZ += intensity * dz / dy;
  }
  if (flux < .006) return [0, 0, 0];
  return [clamp(slopeX / flux, -3, 3), clamp(slopeZ / flux, -3, 3), .48 * (1 - Math.exp(-3.6 * flux))]
    .map(value => Math.round(value * 40) / 40);
}

function projectCasters(casters, region, slopeX = 0, slopeZ = 0) {
  const { x, y, z, width, depth } = region;
  const projection = new THREE.Matrix4().set(
    1 / width, -slopeX / width, 0, (slopeX * y - x) / width,
    0, -slopeZ / depth, 1 / depth, (slopeZ * y - z) / depth,
    0, -1, 0, 0,
    0, 0, 0, 1
  );
  const depths = new Float32Array(size * size).fill(-Infinity);
  rasterizeShadowTile(casters, projection, 0, depths, size, size, y - .004);
  return depths;
}

function captureTableShadows(models, region, shadowTextures) {
  const kinds = [];
  const casters = captureCasters(models, mesh => {
    const opaque = mesh.castShadow && !mesh.material.transparent
      && (mesh.material.isMeshLambertMaterial || (mesh.visible && mesh.material.userData.tabletopPaper));
    const glass = Boolean(mesh.userData.tabletopShadowCaster);
    if (opaque || glass) kinds.push({ opaque, glass });
    return opaque || glass;
  }, true, createCasterCapture(shadowTextures));
  const solid = [];
  const glass = [];
  for (const [i, caster] of casters.entries()) {
    if (kinds[i].opaque) solid.push(caster);
    if (kinds[i].glass) glass.push({ ...caster, alpha: undefined });
  }
  const { y, width, depth } = region;
  const under = projectCasters([...solid, ...glass], region);
  const contact = blurShadowTile(Float32Array.from(under, height => 1 - smoothstep(-height - y, .018, .107)),
    size, width, depth, .039);
  return { solid, glass, contact, projected: null, slopeX: null, slopeZ: null };
}

function writeTile(values, tile, region, shadows, [slopeX, slopeZ, strength]) {
  const { solid, glass, contact } = shadows;
  const { y, width, depth } = region;
  if (strength > 0 && (shadows.slopeX !== slopeX || shadows.slopeZ !== slopeZ)) {
    const opaque = projectCasters(solid, region, slopeX, slopeZ);
    const clear = glass.length ? projectCasters(glass, region, slopeX, slopeZ) : null;
    const opacity = Float32Array.from(opaque, (height, i) => {
      const shadow = 1 - smoothstep(-height - y, .17, .55);
      const transmission = clear ? .44 * (1 - smoothstep(-clear[i] - y, .15, .32)) : 0;
      return shadow + (1 - shadow) * transmission;
    });
    shadows.projected = blurShadowTile(opacity, size, width, depth, .059);
    shadows.slopeX = slopeX;
    shadows.slopeZ = slopeZ;
  }
  const projected = strength > 0 ? shadows.projected : null;
  for (let row = 0; row < size; row++) {
    for (let column = 0; column < size; column++) {
      const i = row * size + column;
      const near = .57 * contact[i];
      const cast = projected ? strength * projected[i] : 0;
      values[row * atlasWidth + tile * size + column] = Math.round(255 * (near + (1 - near) * cast));
    }
  }
}

export function createTabletopShadows() {
  const values = new Uint8Array(atlasWidth * size);
  const texture = new THREE.DataTexture(values, atlasWidth, size, THREE.RedFormat);
  texture.minFilter = texture.magFilter = THREE.LinearFilter;
  const regions = [];
  const tables = new Map();
  const cachedShadows = new Map();
  // Animated poses need fresh world coordinates but can share alpha masks.
  const shadowTextures = new WeakMap();
  const writtenTiles = [];
  const sample = { light: 0, shade: 0 };
  let cachedCafeAppearance;
  let poweredCafeLights;
  return {
    values, texture, regions,
    update(models, sunlight, transmission, cafeAppearance, localLights = null) {
      tables.clear();
      for (const model of models) {
        const top = model.userData.tabletop;
        if (!model.visible || !top?.surfaceSize) continue;
        if (!tables.has(top)) tables.set(top, []);
        tables.get(top).push(model);
      }
      // Keep each cafe light group's strength when reusing the projected shadows.
      if (!localLights && cachedCafeAppearance !== cafeAppearance) {
        poweredCafeLights = cafeLights.map(light => ({
          ...light, power: light.power * (1 - Math.exp(-.65 * cafeAppearance.groups[light.group].strength))
        }));
        cachedCafeAppearance = cafeAppearance;
      }
      const lights = localLights ? roomTableLights(localLights) : poweredCafeLights;
      let tile = 0;
      let changed = false;
      for (const [top, casters] of tables) {
        if (tile === tabletopShadowLimit) break;
        const key = [top.x, top.y, top.z, ...top.surfaceSize, ...casters.flatMap(model => [
          model.id, model.userData.tabletopModel, model.userData.tabletopPose,
          model.position.x, model.position.y, model.position.z, model.rotation.y, model.scale.x
        ])].join('/');
        let cached = cachedShadows.get(top);
        if (cached?.key !== key) {
          const [width, depth] = top.surfaceSize;
          const region = { x: top.x - width / 2, z: top.z - depth / 2, y: top.y, width, depth };
          cached = { key, region, shadows: captureTableShadows(casters, region, shadowTextures), tile, direction: null };
          cachedShadows.set(top, cached);
        }
        if (!cached.direction || localLights || cached.sunlight !== sunlight ||
            cached.transmission !== transmission || cached.cafeAppearance !== cafeAppearance) {
          cached.direction = shadowDirection(top, casters, lights, 1, sunlight, transmission, sample);
          cached.sunlight = sunlight;
          cached.transmission = transmission;
          cached.cafeAppearance = cafeAppearance;
        }
        const direction = cached.direction.join('/');
        const previous = writtenTiles[tile];
        if (previous?.cached !== cached || previous.direction !== direction) {
          writeTile(values, tile, cached.region, cached.shadows, cached.direction);
          regions[tile] = cached.region;
          writtenTiles[tile] = { cached, direction };
          changed = true;
        }
        cached.tile = tile;
        tile++;
      }
      for (const [top, cached] of cachedShadows) {
        if (writtenTiles[cached.tile]?.cached !== cached || cached.tile >= tile) cachedShadows.delete(top);
      }
      writtenTiles.length = regions.length = tile;
      if (changed) texture.needsUpdate = true;
    }
  };
}

export function sampleTabletopShadow({ values, regions }, x, y, z) {
  for (let tile = 0; tile < regions.length; tile++) {
    const area = regions[tile];
    if (Math.abs(y - area.y) > heightTolerance || x < area.x || x > area.x + area.width
      || z < area.z || z > area.z + area.depth) continue;
    const col = clamp((x - area.x) * size / area.width - .5, 0, size - 1);
    const row = clamp((z - area.z) * size / area.depth - .5, 0, size - 1);
    const ix = Math.floor(col), iz = Math.floor(row);
    const start = iz * atlasWidth + tile * size + ix;
    const right = Number(ix < size - 1);
    const down = iz < size - 1 ? atlasWidth : 0;
    return lerp(lerp(values[start], values[start + right], col - ix),
      lerp(values[start + down], values[start + down + right], col - ix), row - iz) / 255;
  }
  return -1;
}

export const tabletopShadowShader = `
  uniform sampler2D tabletopShadowMap;
  uniform int tabletopShadowCount;
  uniform vec4 tabletopShadowBounds[${tabletopShadowLimit}];
  uniform float tabletopShadowY[${tabletopShadowLimit}];

  vec3 applyTabletopShadow(vec3 rgb, vec3 position) {
    for (int tile = 0; tile < ${tabletopShadowLimit}; tile++) {
      if (tile >= tabletopShadowCount) break;
      if (abs(position.y - tabletopShadowY[tile]) > ${heightTolerance}) continue;
      vec4 bounds = tabletopShadowBounds[tile];
      vec2 uv = (position.xz - bounds.xy) / bounds.zw;
      if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) continue;
      vec2 pixel = clamp(uv * ${size}.0, vec2(.5), vec2(${size - .5}));
      float shade = texture2D(tabletopShadowMap,
        (pixel + vec2(float(tile) * ${size}.0, 0.0)) / vec2(${atlasWidth}.0, ${size}.0)).r;
      float ambient = max(0.0, ${tabletopAmbient} - max(rgb.r, max(rgb.g, rgb.b)));
      return (rgb + ambient * vec3(.87, .94, 1.0))
        * (vec3(1.0) - shade * vec3(${tabletopShadowTint.map(channel => channel.toFixed(2)).join(', ')}));
    }
    return rgb;
  }
`;

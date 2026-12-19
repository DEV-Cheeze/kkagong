import * as THREE from './vendor/three.module.min.js';
import { captureCasters, projectShadowTile, rasterizeShadowTile } from './shadow-raster.js';

const size = 640;
const width = 2 * size;
const nearBlend = 14;
const regions = [
  { center: new THREE.Vector3(1, -.1, -5), width: 17, height: 15, bias: .035 },
  { center: new THREE.Vector3(0, .5, -46), width: 236, height: 122, bias: .235 }
];

export function createRiverShadows(groups, receives, casts = receives) {
  const meshes = captureCasters(groups, object => receives(object) && casts(object));
  const data = new Float32Array(width * size);
  const texture = new THREE.DataTexture(data, width, size, THREE.RedFormat, THREE.FloatType);
  const matrices = regions.map(() => new THREE.Matrix4());
  const light = new THREE.Vector3();
  const right = new THREE.Vector3();
  const up = new THREE.Vector3();
  const worldUp = new THREE.Vector3(0, 1, 0);
  let lastDirection;
  let visible = false;
  let look;
  let transmission = 1;
  const uniforms = {
    riverShadowDepth: { value: texture },
    riverNearShadow: { value: matrices[0] },
    riverFarShadow: { value: matrices[1] },
    riverShadowDirection: { value: light },
    riverShadowStrength: { value: 0 },
    riverShadowSoftness: { value: 1 }
  };

  function update() {
    if (!visible || !look) {
      uniforms.riverShadowStrength.value = 0;
      return;
    }
    const sun = look.solarVector;
    const moon = look.lunarVector;
    const day = sun[1] > .02 && look.interiorDaylight > .11;
    const clear = look.weather === 'clear';
    const direction = clear ? (day ? sun : moon) : [-.24, .96, .16];
    const azimuth = Math.round(Math.atan2(-direction[0], -direction[2]) * 21) / 21;
    const elevation = Math.round(Math.asin(Math.max(.08, direction[1])) * 28) / 28;
    const key = azimuth + '/' + elevation;
    uniforms.riverShadowStrength.value = clear
      ? (day ? (.27 + .28 * look.direct) * (.28 + .72 * transmission) : .29)
      : (day ? .32 : .27);
    uniforms.riverShadowSoftness.value = clear && day ? 1.56 - .76 * transmission : 1.56;
    if (key === lastDirection) return;
    lastDirection = key;
    light.set(Math.sin(azimuth) * Math.cos(elevation), Math.sin(elevation), Math.cos(azimuth) * Math.cos(elevation));
    right.crossVectors(worldUp, light).normalize();
    up.crossVectors(light, right);
    data.fill(-1e6);
    for (const [i, region] of regions.entries()) {
      rasterizeShadowTile(meshes, projectShadowTile(matrices[i], region, light, right, up), i, data, size, width);
    }
    texture.needsUpdate = true;
  }

  function cover(tile, u, v, depth, spread) {
    const minX = Math.floor(u - spread);
    const maxX = Math.floor(u + spread);
    const minY = Math.floor(v - spread) * width + tile * size;
    const maxY = Math.floor(v + spread) * width + tile * size;
    return (Number(data[minY + minX] > depth) + Number(data[minY + maxX] > depth)
      + Number(data[maxY + minX] > depth) + Number(data[maxY + maxX] > depth)) * .25;
  }

  const shadows = {
    uniforms,
    setVisible(value) {
      if (visible === value) return;
      visible = value;
      update();
    },
    setLook(value) {
      look = value;
      update();
    },
    setSunTransmission(value) {
      transmission = value;
      update();
    },
    sample(x, y, z, incidence) {
      const direction = .58 + .42 * Math.max(0, incidence);
      const depth = light.x * x + light.y * y + light.z * z;
      const spread = uniforms.riverShadowSoftness.value;
      let farWeight = 1;
      let shadow = 0;
      for (let tile = 0; tile < matrices.length; tile++) {
        const m = matrices[tile].elements;
        const u = (m[0] * x + m[4] * y + m[8] * z + m[12]) * size;
        const v = (m[1] * x + m[5] * y + m[9] * z + m[13]) * size;
        const edge = Math.min(u, v, size - u, size - v);
        if (edge < 2) continue;
        const coverage = cover(tile, u, v, depth + regions[tile].bias / direction, spread);
        if (tile === 1) {
          shadow += farWeight * coverage;
          break;
        }
        farWeight = 1 - THREE.MathUtils.smoothstep(edge, 2, nearBlend);
        shadow = (1 - farWeight) * coverage;
        if (farWeight === 0) break;
      }
      return 1 - shadow * uniforms.riverShadowStrength.value * direction;
    }
  };
  for (const group of groups) group.traverse(object => {
    if (object.isMesh && receives(object)) object.material.riverShadows = shadows;
  });
  return shadows;
}

export function shadeRiverMaterial(shader, shadows) {
  Object.assign(shader.uniforms, shadows.uniforms);
  shader.vertexShader = 'varying vec3 vRiverWorld;\n' + shader.vertexShader.replace(
    '#include <project_vertex>',
    '#include <project_vertex>\nvRiverWorld = (modelMatrix * vec4(transformed, 1.0)).xyz;'
  );
  shader.fragmentShader = `
    varying vec3 vRiverWorld;
    uniform highp sampler2D riverShadowDepth;
    uniform mat4 riverNearShadow;
    uniform mat4 riverFarShadow;
    uniform vec3 riverShadowDirection;
    uniform float riverShadowStrength;
    uniform float riverShadowSoftness;
    const float riverAtlasSize = ${size}.0;
    bool inRiverTile(vec2 uv) {
      vec2 px = uv * riverAtlasSize;
      return all(greaterThanEqual(px, vec2(2.0))) && all(lessThanEqual(px, vec2(riverAtlasSize-2.0)));
    }
    float riverVisibility(vec3 point, int tile, float bias) {
      if (!inRiverTile(point.xy)) return 1.0;
      float covered = 0.0;
      for (int y = -1; y <= 1; y += 2) for (int x = -1; x <= 1; x += 2) {
        vec2 tap = point.xy * riverAtlasSize + vec2(float(x), float(y)) * riverShadowSoftness;
        ivec2 pixel = ivec2(tap) + ivec2(tile * ${size}, 0);
        covered += step(point.z + bias, texelFetch(riverShadowDepth, pixel, 0).r);
      }
      return 1.0 - covered * 0.25;
    }
    float riverLighting() {
      if (riverShadowStrength <= 0.0) return 1.0;
      vec3 surface = normalize(cross(dFdx(vRiverWorld), dFdy(vRiverWorld)));
      float incidence = 0.58 + 0.42 * max(0.0, dot(surface, riverShadowDirection));
      vec4 nearPoint = riverNearShadow * vec4(vRiverWorld, 1.0);
      vec2 distanceToEdge = min(nearPoint.xy, vec2(1.0) - nearPoint.xy) * riverAtlasSize;
      float nearWeight = smoothstep(2.0, ${nearBlend}.0, min(distanceToEdge.x, distanceToEdge.y));
      float visible = riverVisibility(nearPoint.xyz, 0, ${regions[0].bias} / incidence);
      if (nearWeight < 1.0) {
        vec3 farPoint = (riverFarShadow * vec4(vRiverWorld, 1.0)).xyz;
        float distant = riverVisibility(farPoint, 1, ${regions[1].bias} / incidence);
        visible = mix(distant, visible, nearWeight);
      }
      return 1.0 - (1.0 - visible) * riverShadowStrength * incidence;
    }
  ` + shader.fragmentShader.replace('#include <opaque_fragment>',
    'outgoingLight *= riverLighting();\n#include <opaque_fragment>');
}

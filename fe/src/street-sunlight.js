import * as THREE from './vendor/three.module.min.js';
import { room } from './cafe-lighting.js';
import { captureCasters, projectShadowTile, rasterizeShadowTile, serializeCasters } from './shadow-raster.js';

const tileSize = 640;
const atlasWidth = tileSize * 2;
const blendWidth = 11;
const depthFade = .064;
const leafBias = .085;
const grazingStart = .08;
const grazingEnd = .26;
const indirectVisibility = .48;
const regions = [
  { center: new THREE.Vector3(0, 2.8, 15.6), width: 32, height: 26, bias: .060 },
  { center: new THREE.Vector3(0, 4.0, 38.5), width: 140, height: 85, bias: .18 }
];

export const streetLightStartZ = room.frontZ + .12;
export const sunlitGain = [.24, .18, .080];
export const sunlitFill = [.043, .031, .013];
export const shadowTint = [.38, .334, .271];
export const leafSunlitFill = [.114, .110, .026];
export const asphaltSunlitGain = [.145, .134, .112];
export const asphaltSunlitFill = [.017, .017, .015];

export function lightStreetChannel(value, gain, fill, shadow, sun, shade) {
  const headroom = Math.max(0, 1 - value / 255);
  return Math.min(255, value * (1 + sun * gain * (.34 + .66 * headroom) - shade * shadow)
    + sun * fill * (255 - value));
}

function shadowCoverage(blocker, receiver) {
  return THREE.MathUtils.clamp((blocker - receiver) / depthFade, 0, 1);
}

function castStreetShadow(mesh) {
  const { material } = mesh;
  // Printed lettering is part of the wall surface. Cutout foliage still casts a silhouette.
  return (material.isMeshLambertMaterial || material.isMeshStandardMaterial) && !material.transparent
    && (material.alphaTest === 0 || material.userData.streetLeaves);
}

export function bakeStreetShadow(casters, matrices) {
  const depth = new Float32Array(atlasWidth * tileSize);
  depth.fill(-1e6);
  for (const [i, elements] of matrices.entries()) {
    rasterizeShadowTile(casters, { elements }, i, depth, tileSize, atlasWidth, .16);
  }
  return depth;
}

export function createStreetSunlight(town, onReady = () => {}) {
  let depth = new Float32Array(atlasWidth * tileSize);
  const texture = new THREE.DataTexture(depth, atlasWidth, tileSize, THREE.RedFormat, THREE.FloatType);
  const matrices = regions.map(() => new THREE.Matrix4());
  const direction = new THREE.Vector3();
  const right = new THREE.Vector3();
  const up = new THREE.Vector3();
  const worldUp = new THREE.Vector3(0, 1, 0);
  const uniforms = {
    streetShadowDepth: { value: texture },
    streetNearShadow: { value: matrices[0] },
    streetFarShadow: { value: matrices[1] },
    streetLightDirection: { value: direction },
    streetLightAmount: { value: 0 }
  };
  let visible = false;
  let look;
  let transmission = 1;
  let lastAngle;
  let shadowRevision = 0;
  let casters;
  let job;
  let worker;
  let workerFailed = false;
  let resolveInitial;
  const initialBake = new Promise(resolve => { resolveInitial = resolve; });

  function publish(request, values) {
    depth = values;
    texture.image.data = values;
    texture.needsUpdate = true;
    direction.copy(request.direction);
    right.copy(request.right);
    up.copy(request.up);
    for (const [i, values] of request.matrices.entries()) matrices[i].fromArray(values);
    lastAngle = request.key;
    shadowRevision++;
    resolveInitial();
  }

  function requestBake(azimuth, altitude, key) {
    if (job || key === lastAngle) return;
    const direction = new THREE.Vector3(Math.sin(azimuth) * Math.cos(altitude), Math.sin(altitude), Math.cos(azimuth) * Math.cos(altitude));
    const right = new THREE.Vector3().crossVectors(worldUp, direction).normalize();
    const up = new THREE.Vector3().crossVectors(direction, right);
    const matrices = regions.map(region => projectShadowTile(new THREE.Matrix4(), region, direction, right, up).toArray());
    const request = { key, direction, right, up, matrices };
    function bakeLocally() {
      casters ??= captureCasters([town], castStreetShadow, true);
      publish(request, bakeStreetShadow(casters, matrices));
    }
    if (workerFailed || typeof Worker === 'undefined') {
      bakeLocally();
      return;
    }
    try {
      const initialize = !worker;
      worker ??= new Worker(new URL('./street-shadow-worker.js', import.meta.url), { type: 'module' });
      worker.onmessage = ({ data }) => {
        publish(request, data);
        job = null;
        update();
        onReady();
      };
      worker.onerror = worker.onmessageerror = () => {
        worker.terminate();
        worker = null;
        workerFailed = true;
        job = null;
        update();
        resolveInitial();
        onReady();
      };
      const message = { matrices };
      if (initialize) {
        casters = captureCasters([town], castStreetShadow, true);
        message.casters = serializeCasters(casters);
      }
      worker.postMessage(message, message.casters?.map(({ world }) => world.buffer) ?? []);
      casters = null;
      job = request;
    } catch {
      worker?.terminate();
      worker = null;
      workerFailed = true;
      bakeLocally();
    }
  }

  function update() {
    const [east, sunY, south] = look?.solarVector ?? [0, 0, 1];
    const amount = look?.weather === 'clear'
      ? THREE.MathUtils.smoothstep(sunY, .113, .67) * look.direct * transmission : 0;
    uniforms.streetLightAmount.value = 0;
    if (amount <= .001) return;
    // Cache nearby light angles for the static geometry.
    const azimuth = Math.round(Math.atan2(east, south) * 104) / 104;
    const altitude = Math.round(Math.asin(sunY) * 110) / 110;
    const key = azimuth + '/' + altitude;
    if (visible || !lastAngle) requestBake(azimuth, altitude, key);
    if (visible && lastAngle) uniforms.streetLightAmount.value = amount;
  }

  function visibility(x, y, z, nx, ny, nz, incidence, facing, leaf) {
    const lightDepth = direction.x * x + direction.y * y + direction.z * z;
    // Compare each tap to the depth of the receiving plane at that tap.
    const receiverSlope = leaf > 0 ? 0 : -1 / Math.max(incidence, grazingEnd);
    const across = (right.x * nx + right.y * ny + right.z * nz) * receiverSlope / tileSize;
    const vertical = (up.x * nx + up.y * ny + up.z * nz) * receiverSlope / tileSize;
    let shade = 0;
    let remaining = 1;
    for (let tile = 0; tile < matrices.length; tile++) {
      const m = matrices[tile].elements;
      const u = (m[0] * x + m[4] * y + m[8] * z + m[12]) * tileSize;
      const v = (m[1] * x + m[5] * y + m[9] * z + m[13]) * tileSize;
      const edge = Math.min(u, v, tileSize - u, tileSize - v);
      const weight = THREE.MathUtils.smoothstep(edge, 2, blendWidth);
      if (weight <= 0) continue;
      const region = regions[tile];
      const receiver = lightDepth + region.bias * (1.4 - .4 * facing) + (leaf > 0 ? leafBias : 0);
      const centerX = Math.floor(u);
      const centerY = Math.floor(v);
      const fractionX = u - centerX;
      const fractionY = v - centerY;
      // Quadratic weights cross texel boundaries continuously, even for thin shadows.
      const left = .5 * (1 - fractionX) ** 2;
      const right = .5 * fractionX ** 2;
      const middle = 1 - left - right;
      const bottom = .5 * (1 - fractionY) ** 2;
      const top = .5 * fractionY ** 2;
      const slopeX = across * region.width;
      const slopeY = vertical * region.height;
      const firstDepth = receiver - (fractionX + .5) * slopeX - (fractionY + .5) * slopeY;
      let first = (centerY - 1) * atlasWidth + tile * tileSize + centerX - 1;
      let coverage = 0;
      for (let row = 0; row < 3; row++, first += atlasWidth) {
        const receiver = firstDepth + row * slopeY;
        const stripe = left * shadowCoverage(depth[first], receiver)
          + middle * shadowCoverage(depth[first + 1], receiver + slopeX)
          + right * shadowCoverage(depth[first + 2], receiver + 2 * slopeX);
        const rowWeight = row === 0 ? bottom : row === 2 ? top : 1 - bottom - top;
        coverage += stripe * rowWeight;
      }
      shade += coverage * weight * remaining;
      remaining *= 1 - weight;
      if (remaining === 0) break;
    }
    return 1 - shade;
  }

  return {
    uniforms,
    get shadowRevision() { return shadowRevision; },
    pendingInitialBake() { return job && !lastAngle ? initialBake : undefined; },
    setVisible(value) {
      if (visible === value) return;
      visible = value;
      update();
    },
    setLook(value) { look = value; update(); },
    setSunTransmission(value) { transmission = value; update(); },
    sample(x, y, z, nx, ny, nz, leaf, sample) {
      const incidence = nx * direction.x + ny * direction.y + nz * direction.z;
      const facing = leaf > 0 ? .38 + .62 * THREE.MathUtils.smoothstep(leaf, .30, .90)
        : THREE.MathUtils.smoothstep(incidence, .02, .77);
      // Light running nearly parallel to a wall has too little direct contribution for a hard shadow.
      const direct = leaf > 0 ? 1 : THREE.MathUtils.smoothstep(incidence, grazingStart, grazingEnd);
      const visible = direct > 0 ? THREE.MathUtils.lerp(indirectVisibility,
        visibility(x, y, z, nx, ny, nz, incidence, facing, leaf), direct) : indirectVisibility;
      const amount = uniforms.streetLightAmount.value;
      sample.sun = amount * visible * (.20 + .80 * facing);
      sample.shade = amount * (1 - visible) * (leaf > 0 ? .72 : 1);
      return sample;
    }
  };
}

export const streetSunlightShader = `
  uniform highp sampler2D streetShadowDepth;
  uniform mat4 streetNearShadow;
  uniform mat4 streetFarShadow;
  uniform vec3 streetLightDirection;
  uniform float streetLightAmount;

  float streetShadowCoverage(ivec2 pixel, float receiver) {
    float blocker = texelFetch(streetShadowDepth, pixel, 0).r;
    return clamp((blocker - receiver) / ${depthFade}, 0.0, 1.0);
  }

  float streetTileWeight(vec2 pixel) {
    vec2 edge = min(pixel, ${tileSize}.0 - pixel);
    return smoothstep(2.0, ${blendWidth}.0, min(edge.x, edge.y));
  }

  float streetOcclusion(vec3 coord, vec3 normal, float receiverSlope, mat4 projection, int tile, float bias) {
    vec2 pixel = coord.xy * ${tileSize}.0;
    vec2 fraction = fract(pixel);
    vec2 remain = vec2(1.0) - fraction;
    vec2 low = .5 * remain * remain;
    vec2 high = .5 * fraction * fraction;
    vec2 middle = vec2(1.0) - low - high;
    vec3 right = vec3(projection[0].x, projection[1].x, projection[2].x);
    vec3 up = vec3(projection[0].y, projection[1].y, projection[2].y);
    vec2 slope = vec2(dot(right, normal), dot(up, normal)) / vec2(dot(right, right), dot(up, up));
    slope *= receiverSlope / ${tileSize}.0;
    ivec2 first = ivec2(floor(pixel)) + ivec2(tile * ${tileSize} - 1, -1);
    float firstDepth = coord.z + bias - dot(fraction + .5, slope);
    vec3 weights = vec3(low.y, middle.y, high.y);
    float shade = 0.0;
    for (int row = 0; row < 3; row++) {
      ivec2 at = first + ivec2(0, row);
      float receiver = firstDepth + float(row) * slope.y;
      float stripe = low.x * streetShadowCoverage(at, receiver)
        + middle.x * streetShadowCoverage(at + ivec2(1, 0), receiver + slope.x)
        + high.x * streetShadowCoverage(at + ivec2(2, 0), receiver + 2.0 * slope.x);
      shade += weights[row] * stripe;
    }
    return shade;
  }

  vec3 applyStreetSunlight(vec3 rgb, vec3 position) {
    if (streetLightAmount <= .001 || position.z < ${streetLightStartZ.toFixed(2)}) return rgb;
    vec4 surface = texture2D(frameSurface, vUv);
    if (surface.a < .5) return rgb;
    bool leaf = surface.a < .95;
    bool asphalt = surface.a >= .95 && surface.a < .99;
    float heightInLeaves = clamp((surface.a - .54) / .38, 0.0, 1.0);
    vec3 normal = normalize(mat3(cameraWorld) * (surface.xyz * 2.0 - 1.0));
    float incidence = dot(normal, streetLightDirection);
    float facing = leaf ? .38 + .62 * smoothstep(.30, .90, heightInLeaves) : smoothstep(.02, .77, incidence);
    float direct = leaf ? 1.0 : smoothstep(${grazingStart}, ${grazingEnd}, incidence);
    float visible = ${indirectVisibility};
    if (direct > 0.0) {
      float bias = 1.4 - .4 * facing;
      float foliageOffset = leaf ? ${leafBias} : 0.0;
      float receiverSlope = leaf ? 0.0 : -1.0 / max(incidence, ${grazingEnd});
      vec3 nearPoint = (streetNearShadow * vec4(position, 1.0)).xyz;
      float nearWeight = streetTileWeight(nearPoint.xy * ${tileSize}.0);
      float coverage = 0.0;
      if (nearWeight > 0.0) {
        coverage = nearWeight * streetOcclusion(nearPoint, normal, receiverSlope, streetNearShadow, 0,
          ${regions[0].bias} * bias + foliageOffset);
      }
      if (nearWeight < 1.0) {
        vec3 farPoint = (streetFarShadow * vec4(position, 1.0)).xyz;
        float farWeight = streetTileWeight(farPoint.xy * ${tileSize}.0);
        if (farWeight > 0.0) {
          coverage += (1.0 - nearWeight) * farWeight * streetOcclusion(farPoint, normal, receiverSlope, streetFarShadow, 1,
            ${regions[1].bias} * bias + foliageOffset);
        }
      }
      visible = mix(visible, 1.0 - coverage, direct);
    }
    float sun = streetLightAmount * visible * (.20 + .80 * facing);
    float shade = streetLightAmount * (1.0 - visible) * (leaf ? .72 : 1.0);
    vec3 headroom = max(vec3(0.0), vec3(1.0) - rgb);
    vec3 gain = sun * (asphalt ? vec3(${asphaltSunlitGain.join(', ')}) : vec3(${sunlitGain.join(', ')})) * (.34 + .66 * headroom);
    vec3 fill = asphalt ? vec3(${asphaltSunlitFill.join(', ')})
      : leaf ? vec3(${leafSunlitFill.join(', ')}) : vec3(${sunlitFill.join(', ')});
    return min(vec3(1.0), rgb * (vec3(1.0) + gain - shade * vec3(${shadowTint.join(', ')})) + sun * fill * headroom);
  }
`;

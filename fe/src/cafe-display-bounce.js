import * as THREE from './vendor/three.module.min.js';
import { captureCasters, projectPerspectiveCaster, rasterizeShadowTile } from './shadow-raster.js';

const size = 112;
const frontReach = 2.40;
const rearReach = 3.18;
const tiles = 4;
const near = .075;
const cameraSpan = 3.6;
const { smoothstep, lerp } = THREE.MathUtils;

export function captureDisplayBounce(source, furnishings, width, counterFront, glassBack, capture) {
  const front = source.localToWorld(new THREE.Vector3(0, .57, counterFront + .028));
  const rear = source.localToWorld(new THREE.Vector3(0, .72, glassBack - .023));
  const spread = width * new THREE.Vector3().setFromMatrixColumn(source.matrixWorld, 0).length() * .25;
  const bounds = new THREE.Box3();
  const sides = [
    { center: front, direction: 1, reach: frontReach },
    { center: rear, direction: -1, reach: rearReach }
  ];
  for (const side of sides) {
    const { center, direction, reach } = side;
    const region = new THREE.Box3(
      new THREE.Vector3(center.x - 2.5, 0, center.z + (direction > 0 ? near : -reach)),
      new THREE.Vector3(center.x + 2.5, 3, center.z + (direction > 0 ? reach : -near))
    );
    side.casters = captureCasters([furnishings], mesh => {
      if (!mesh.castShadow || mesh.material.transparent) return false;
      if (mesh.geometry.boundingBox === null) mesh.geometry.computeBoundingBox();
      bounds.copy(mesh.geometry.boundingBox).applyMatrix4(mesh.matrixWorld);
      return bounds.intersectsBox(region);
    }, true, capture);
  }
  return { front, rear, spread, sides };
}

export function rasterizeDisplayBounce({ spread, sides }) {
  const depths = new Float32Array(size * size * tiles);
  for (const [side, { center, direction, casters }] of sides.entries()) {
    for (const [index, offset] of [-spread, spread].entries()) {
      const projection = {
        origin: new THREE.Vector3(center.x + offset, center.y, center.z),
        right: new THREE.Vector3(1 / cameraSpan, 0, 0),
        up: new THREE.Vector3(0, 1 / cameraSpan, 0),
        forward: new THREE.Vector3(0, 0, direction)
      };
      const perspectiveCasters = casters.flatMap(caster => projectPerspectiveCaster(caster, projection, near, near));
      rasterizeShadowTile(perspectiveCasters, new THREE.Matrix4(), side * 2 + index, depths, size, tiles * size, -Infinity, true);
    }
  }
  return depths;
}

export function createDisplayBounce({ front, rear, spread }, depths) {
  const texture = new THREE.DataTexture(depths, size * tiles, size, THREE.RedFormat, THREE.FloatType);
  texture.minFilter = texture.magFilter = THREE.NearestFilter;
  texture.needsUpdate = true;
  return { front, rear, spread, depths, texture };
}

function visibility(light, tile, dx, dy, dz, nx, ny, nz) {
  const u = .5 + dx / (dz * cameraSpan);
  const v = .5 + dy / (dz * cameraSpan);
  if (u < 0 || u > 1 || v < 0 || v > 1) return 1;

  const px = Math.max(0, Math.min(size - 1, u * size - .5));
  const py = Math.max(0, Math.min(size - 1, v * size - .5));
  const x0 = Math.floor(px), y0 = Math.floor(py);
  const x1 = Math.min(size - 1, x0 + 1), y1 = Math.min(size - 1, y0 + 1);
  const receiver = near / Math.max(near, dz - .032);
  // Compare each tap at the receiver plane so shallow tabletop angles do not self-shadow.
  const slope = near * cameraSpan / (size * Math.min(-.10, dx * nx + dy * ny + dz * nz));
  const left = (x0 - (u * size - .5)) * nx * slope;
  const right = (x1 - (u * size - .5)) * nx * slope;
  const bottom = (y0 - (v * size - .5)) * ny * slope;
  const top = (y1 - (v * size - .5)) * ny * slope;
  const row0 = y0 * tiles * size + tile * size;
  const row1 = y1 * tiles * size + tile * size;
  const lower = lerp(Number(receiver + left + bottom >= light.depths[row0 + x0]),
    Number(receiver + right + bottom >= light.depths[row0 + x1]), px - x0);
  const upper = lerp(Number(receiver + left + top >= light.depths[row1 + x0]),
    Number(receiver + right + top >= light.depths[row1 + x1]), px - x0);
  return lerp(lower, upper, py - y0);
}

export function sampleDisplayBounce(light, x, y, z, nx, ny, nz) {
  const behind = z < light.rear.z;
  const center = behind ? light.rear : light.front;
  const reach = behind ? rearReach : frontReach;
  const dx = x - center.x;
  const dy = y - center.y;
  const dz = behind ? center.z - z : z - center.z;
  const normalZ = behind ? -nz : nz;
  if (dz <= .045 || dz >= reach || Math.abs(dx) >= 2.30 || Math.abs(dy) >= 1.70) return 0;
  const falloff = smoothstep(dz, .045, .18) * (1 - smoothstep(dz, 1.05, reach))
    * (1 - smoothstep(Math.abs(dx), .86, 2.30)) * (1 - smoothstep(Math.abs(dy), .55, 1.70));
  let brightness = 0;
  for (let tile = 0; tile < 2; tile++) {
    const lx = dx + (tile === 0 ? light.spread : -light.spread);
    const distanceSquared = lx * lx + dy * dy + dz * dz;
    const inverse = 1 / Math.sqrt(distanceSquared);
    const facing = Math.max(0, -(lx * nx + dy * ny + dz * normalZ) * inverse);
    if (facing <= 0) continue;
    brightness += facing * dz * inverse * visibility(light, tile + (behind ? 2 : 0), lx, dy, dz, nx, ny, normalZ)
      / (.55 + .46 * distanceSquared);
  }
  const gain = behind ? .59 : .43 * (1 - .42 * smoothstep(ny, .48, .97));
  return gain * falloff * brightness;
}

export const displayBounceTint = [.70, .86, 1];
export const displayDaylightTint = [.84, .93, 1];

export function sampleDisplayDaylight(level, ny, nz) {
  return level * (.055 + .24 * Math.max(0, ny * .25 + nz * .968));
}

export const displayDaylightShader = `
  uniform float cafeDisplayDaylight;

  float sampleDisplayDaylight(vec3 normal) {
    return cafeDisplayDaylight * (.055 + .24 * max(0.0, dot(normal, vec3(0.0, .25, .968))));
  }
`;

// Two samples across the glass front approximate a broad light and soften its shadows.
export const displayBounceShader = `
  uniform bool hasCafeDisplayLight;
  uniform vec4 cafeDisplayEmitter;
  uniform vec3 cafeDisplayRearEmitter;
  uniform sampler2D cafeDisplayOcclusion;

  float displayLightTap(vec2 pixel, float tile, float receiver) {
    vec2 uv = (pixel + vec2(tile * ${size}.0 + .5, .5)) / vec2(${tiles * size}.0, ${size}.0);
    return step(texture2D(cafeDisplayOcclusion, uv).r, receiver);
  }

  float displayLightVisibility(vec3 delta, vec3 normal, float tile) {
    vec2 uv = vec2(.5) + delta.xy / (delta.z * ${cameraSpan});
    if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) return 1.0;
    vec2 pixel = clamp(uv * ${size}.0 - .5, vec2(0.0), vec2(${size - 1}.0));
    vec2 low = floor(pixel), high = min(low + 1.0, ${size - 1}.0);
    vec2 ratio = pixel - low;
    float receiver = ${near} / max(${near}, delta.z - .032);
    vec2 slope = normal.xy * (${near} * ${cameraSpan} / (${size}.0 * min(-.10, dot(delta, normal))));
    vec2 exact = uv * ${size}.0 - .5;
    vec2 first = (low - exact) * slope, last = (high - exact) * slope;
    float lower = mix(displayLightTap(low, tile, receiver + first.x + first.y),
      displayLightTap(vec2(high.x, low.y), tile, receiver + last.x + first.y), ratio.x);
    float upper = mix(displayLightTap(vec2(low.x, high.y), tile, receiver + first.x + last.y),
      displayLightTap(high, tile, receiver + last.x + last.y), ratio.x);
    return mix(lower, upper, ratio.y);
  }

  float sampleCafeDisplayLight(vec3 position, vec3 normal) {
    if (!hasCafeDisplayLight) return 0.0;
    bool behind = position.z < cafeDisplayRearEmitter.z;
    vec3 delta = position - (behind ? cafeDisplayRearEmitter : cafeDisplayEmitter.xyz);
    float reach = behind ? ${rearReach} : ${frontReach};
    vec3 facingNormal = normal;
    if (behind) {
      delta.z = -delta.z;
      facingNormal.z = -normal.z;
    }
    if (delta.z <= .045 || delta.z >= reach || abs(delta.x) >= 2.30 || abs(delta.y) >= 1.70) return 0.0;
    float falloff = smoothstep(.045, .18, delta.z) * (1.0 - smoothstep(1.05, reach, delta.z))
      * (1.0 - smoothstep(.86, 2.30, abs(delta.x))) * (1.0 - smoothstep(.55, 1.70, abs(delta.y)));
    float brightness = 0.0;
    for (int i = 0; i < 2; i++) {
      vec3 ray = vec3(delta.x + (i == 0 ? cafeDisplayEmitter.w : -cafeDisplayEmitter.w), delta.yz);
      float distanceSquared = dot(ray, ray);
      float distanceInverse = inversesqrt(distanceSquared);
      float facing = max(0.0, -dot(ray, facingNormal) * distanceInverse);
      float tile = float(i) + (behind ? 2.0 : 0.0);
      if (facing > 0.0) brightness += facing * ray.z * distanceInverse * displayLightVisibility(ray, facingNormal, tile)
        / (.55 + .46 * distanceSquared);
    }
    float gain = behind ? .59 : .43 * (1.0 - .42 * smoothstep(.48, .97, normal.y));
    return gain * falloff * brightness;
  }
`;

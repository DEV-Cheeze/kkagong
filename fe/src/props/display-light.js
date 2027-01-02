import { MathUtils, Vector3 } from '../vendor/three.module.min.js';

const { lerp, smoothstep } = MathUtils;
// Street reflection uses layer 2. Keep composited table display glows separate.
export const displaySpillLayer = 3;
export const avatarDisplayTint = [.018, .046, .102];

export function createDisplayEmitter(surface) {
  return { surface, position: new Vector3(), direction: new Vector3(), range: 0, strength: 0 };
}

export function collectDisplayEmitter(lights, emitter) {
  if (!emitter?.strength) return;
  const { surface, position, direction } = emitter;
  surface.updateWorldMatrix(true, false);
  position.setFromMatrixPosition(surface.matrixWorld);
  direction.setFromMatrixColumn(surface.matrixWorld, 2);
  emitter.range = .2 + direction.length() * 1.7;
  direction.normalize();
  lights.push(emitter);
}

function sampleDisplayLight(lights, x, y, z, facingX, facingZ) {
  let amount = 0;
  for (const { position, direction, range, strength } of lights) {
    const dx = x - position.x, dy = y - position.y, dz = z - position.z;
    const distance = Math.hypot(dx, dy, dz);
    if (!distance || distance >= range) continue;
    const angle = (dx * direction.x + dy * direction.y + dz * direction.z) / distance;
    const beam = smoothstep(angle, .43, .91);
    const facing = Math.max(0, -(dx * facingX + dz * facingZ) / distance);
    const falloff = 1 - smoothstep(distance / range, .22, 1);
    amount += .9 * strength * beam * falloff * (.26 + .74 * facing);
  }
  return Math.min(.88, amount);
}

export function lightAvatarFromDisplays(output, sprite, seat, lights) {
  if (!lights.length) {
    output.set(0, 0, 0, 0);
    return;
  }
  const sideX = Math.cos(sprite.rotation.y) * .25;
  const sideZ = -Math.sin(sprite.rotation.y) * .25;
  const facingX = Math.sin(seat.heading), facingZ = Math.cos(seat.heading);
  const torso = seat.height + .41, head = seat.height + .77;
  output.set(
    sampleDisplayLight(lights, seat.x - sideX, torso, seat.z - sideZ, facingX, facingZ),
    sampleDisplayLight(lights, seat.x + sideX, torso, seat.z + sideZ, facingX, facingZ),
    sampleDisplayLight(lights, seat.x - sideX, head, seat.z - sideZ, facingX, facingZ),
    sampleDisplayLight(lights, seat.x + sideX, head, seat.z + sideZ, facingX, facingZ)
  );
}

export function avatarDisplayAmount(u, v, light, albedo) {
  const side = smoothstep(u, .24, .76);
  const head = smoothstep(v, .48, .77);
  const body = smoothstep(v, .28, .57) * (1 - .40 * smoothstep(v, .83, 1));
  const energy = lerp(lerp(light.x, light.y, side), lerp(light.z, light.w, side), head) * body;
  return energy * smoothstep(albedo, .12, .60);
}

export const avatarDisplayLightShader = `
  uniform vec4 displayLight;

  float avatarDisplayAmount(vec2 uv, float albedo) {
    float side = smoothstep(.24, .76, uv.x);
    float head = smoothstep(.48, .77, uv.y);
    float body = smoothstep(.28, .57, uv.y) * (1.0 - .40 * smoothstep(.83, 1.0, uv.y));
    float energy = mix(mix(displayLight.x, displayLight.y, side), mix(displayLight.z, displayLight.w, side), head) * body;
    return energy * smoothstep(.12, .60, albedo);
  }
`;

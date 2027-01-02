import { room, storefrontOpenings } from './cafe-map.js';

export const cafeBaseAmbient = .84;
export const cafeLampReferenceDaylight = .50;

const left = Math.min(...storefrontOpenings.map(pane => pane.left)) * room.widthScale;
const right = Math.max(...storefrontOpenings.map(pane => pane.right)) * room.widthScale;
const bottom = Math.min(...storefrontOpenings.map(pane => pane.bottom));
const top = Math.max(...storefrontOpenings.map(pane => pane.top));
const nightFloor = .053;
const roomBounce = .12;
const distanceFalloff = .067;
const apertureFalloff = .18;

export function windowDaylightStrength(daylight, transmission) {
  const sky = Math.min(1, Math.max(0, (daylight - nightFloor) / (1 - nightFloor)));
  return sky * (.65 + .35 * transmission);
}

export function windowDaylightReach(x, y, z) {
  const depth = Math.max(0, room.frontZ - z);
  const side = Math.max(0, left - x, x - right);
  const height = Math.max(0, bottom - y, y - top);
  // Approximate the apparent size of the storefront from each point in the room.
  const aperture = 1 / (1 + distanceFalloff * depth * depth + apertureFalloff * (side * side + height * height));
  return roomBounce + (1 - roomBounce) * aperture;
}

export function localCafeDaylight(strength, reach) {
  return Math.min(1, nightFloor + (1 - nightFloor) * strength * reach);
}

export const cafeDaylightShader = `
  uniform float cafeDaylightStrength;

  float windowDaylightReach(vec3 position) {
    float depth = max(0.0, ${room.frontZ.toFixed(6)} - position.z);
    vec2 outside = max(vec2(0.0), max(vec2(${left.toFixed(6)}, ${bottom.toFixed(6)}) - position.xy,
      position.xy - vec2(${right.toFixed(6)}, ${top.toFixed(6)})));
    float aperture = 1.0 / (1.0 + ${distanceFalloff} * depth * depth + ${apertureFalloff} * dot(outside, outside));
    return mix(${roomBounce}, 1.0, aperture);
  }

  float localCafeDaylight(float reach) {
    return min(1.0, mix(${nightFloor}, 1.0, cafeDaylightStrength * reach));
  }
`;

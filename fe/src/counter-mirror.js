import * as THREE from './vendor/three.module.min.js';
import { room } from './cafe-lighting.js';
import { counterTop, prepTop, counterReflectLevel } from './counter-lighting.js';
import { reflectHorizontalCamera } from './river-mirror.js';
import { StaticDrawRanges } from './static-draw-ranges.js';

export const counterReflectionLayer = 1;
export const counterFinishAlpha = .94;
export const counterWoodAlpha = .927;
export const counterMirrorBounds = new THREE.Box3(
  new THREE.Vector3(Math.min(prepTop.left, counterTop.left) * room.widthScale, counterReflectLevel - .026, prepTop.back),
  new THREE.Vector3(counterTop.right * room.widthScale, counterReflectLevel + .026, counterTop.front)
);

export function createCounterMirror() {
  const target = new THREE.WebGLRenderTarget(1, 1, {
    colorSpace: THREE.LinearSRGBColorSpace, stencilBuffer: false,
    minFilter: THREE.LinearFilter, magFilter: THREE.LinearFilter
  });
  const perspective = new THREE.PerspectiveCamera();
  const orthographic = new THREE.OrthographicCamera();
  for (const camera of [perspective, orthographic]) camera.layers.set(counterReflectionLayer);
  const clipping = new THREE.Plane(new THREE.Vector3(0, 1, 0), -counterReflectLevel);
  const frustum = new THREE.Frustum();
  const ranges = new StaticDrawRanges();
  const viewProjection = new THREE.Matrix4();
  const lastView = new THREE.Matrix4();
  const lastProjection = new THREE.Matrix4();
  let valid = false;
  const projection = new THREE.Matrix4();
  const texel = new THREE.Vector2(1, 1);
  const corners = [counterMirrorBounds.min.x, counterMirrorBounds.max.x].flatMap(x =>
    [counterMirrorBounds.min.y, counterMirrorBounds.max.y].flatMap(y =>
      [counterMirrorBounds.min.z, counterMirrorBounds.max.z].map(z => new THREE.Vector4(x, y, z, 1))));
  const clipPoint = new THREE.Vector4();

  function restrictToCounter() {
    target.scissorTest = false;
    let left = 1, bottom = 1, right = -1, top = -1;
    for (const corner of corners) {
      clipPoint.copy(corner).applyMatrix4(projection);
      // If the volume reaches behind the eye, its projected corners do not bound it.
      if (clipPoint.w <= 0) return;
      const x = clipPoint.x / clipPoint.w;
      const y = clipPoint.y / clipPoint.w;
      left = Math.min(left, x);
      right = Math.max(right, x);
      bottom = Math.min(bottom, y);
      top = Math.max(top, y);
    }
    const { width, height } = target;
    // Cover the blur taps and their bilinear neighbors at the edge of the worktop.
    const pad = 3;
    const x = Math.max(0, Math.floor((left * .5 + .5) * width) - pad);
    const y = Math.max(0, Math.floor((bottom * .5 + .5) * height) - pad);
    const endX = Math.min(width, Math.ceil((right * .5 + .5) * width) + pad);
    const endY = Math.min(height, Math.ceil((top * .5 + .5) * height) + pad);
    if (endX <= x || endY <= y) return;
    target.scissor.set(x, y, endX - x, endY - y);
    target.scissorTest = true;
  }

  return {
    texture: target.texture, projection, texel,
    invalidate() { valid = false; },
    resize(width, height) {
      const w = Math.max(1, Math.ceil(width * .55));
      const h = Math.max(1, Math.ceil(height * .55));
      target.setSize(w, h);
      texel.set(1 / w, 1 / h);
      valid = false;
    },
    update(renderer, scene, camera, staticDraws = []) {
      camera.updateMatrixWorld();
      if (camera.matrixWorld.elements[13] <= counterReflectLevel + .008) return false;
      viewProjection.multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse);
      if (!frustum.setFromProjectionMatrix(viewProjection).intersectsBox(counterMirrorBounds)) return false;
      if (valid && lastView.equals(camera.matrixWorld) && lastProjection.equals(camera.projectionMatrix)) return true;

      const mirrored = camera.isPerspectiveCamera ? perspective : orthographic;
      reflectHorizontalCamera(camera, mirrored, counterReflectLevel);
      projection.multiplyMatrices(mirrored.projectionMatrix, mirrored.matrixWorldInverse);
      restrictToCounter();
      const previousTarget = renderer.getRenderTarget();
      const previousClipping = renderer.clippingPlanes;
      const previousBackground = scene.background;
      const shadowUpdate = renderer.shadowMap.needsUpdate;
      renderer.clippingPlanes = [clipping];
      renderer.shadowMap.needsUpdate = false;
      scene.background = null;
      try {
        if (!renderer.shadowMap.autoUpdate) {
          for (const draws of staticDraws) ranges.apply(draws, mirrored, { target, clippingPlane: clipping });
        }
        renderer.setRenderTarget(target);
        renderer.render(scene, mirrored);
      } finally {
        ranges.restore();
        renderer.setRenderTarget(previousTarget);
        renderer.clippingPlanes = previousClipping;
        renderer.shadowMap.needsUpdate = shadowUpdate;
        scene.background = previousBackground;
      }
      lastView.copy(camera.matrixWorld);
      lastProjection.copy(camera.projectionMatrix);
      valid = true;
      return true;
    }
  };
}

export const counterReflectionShader = `
  uniform bool hasCounterMirror;
  uniform sampler2D counterMirrorMap;
  uniform mat4 counterMirrorProjection;
  uniform vec2 counterMirrorTexel;

  vec3 reflectCounter(vec3 rgb, vec3 point, float surface) {
    if (!hasCounterMirror || abs(point.y - ${counterReflectLevel.toFixed(4)}) > .010) return rgb;
    if (abs(surface - ${counterFinishAlpha.toFixed(2)}) > .006) return rgb;
    vec4 projected = counterMirrorProjection * vec4(point, 1.0);
    if (projected.w <= 0.0) return rgb;
    vec2 uv = projected.xy / projected.w * .5 + .5;
    if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) return rgb;
    vec2 stepUV = counterMirrorTexel * 1.1;
    vec4 reflection = texture2D(counterMirrorMap, uv) * .52;
    reflection += .12 * (texture2D(counterMirrorMap, uv + vec2(stepUV.x, 0.0))
      + texture2D(counterMirrorMap, uv - vec2(stepUV.x, 0.0))
      + texture2D(counterMirrorMap, uv + vec2(0.0, stepUV.y))
      + texture2D(counterMirrorMap, uv - vec2(0.0, stepUV.y)));
    if (reflection.a <= .002) return rgb;
    vec3 eye = perspective ? normalize(cameraWorld[3].xyz - point) : cameraWorld[2].xyz;
    float grazing = pow(1.0 - clamp(eye.y, 0.0, 1.0), 2.0);
    vec3 finish = displayColor(clamp(reflection.rgb / reflection.a, 0.0, 1.0)) * vec3(1.0, .95, .88);
    return mix(rgb, finish, reflection.a * mix(.28, .46, grazing));
  }
`;

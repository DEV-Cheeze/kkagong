import * as THREE from './vendor/three.module.min.js';
import { reflectHorizontalCamera } from './river-mirror.js';
import { StaticDrawRanges } from './static-draw-ranges.js';

export const streetReflectionLayer = 2;
export const asphaltLevel = -.052;

export function createStreetReflection() {
  const target = new THREE.WebGLRenderTarget(1, 1, {
    colorSpace: THREE.LinearSRGBColorSpace, minFilter: THREE.LinearFilter,
    magFilter: THREE.LinearFilter, stencilBuffer: false
  });
  const mirrored = new THREE.PerspectiveCamera();
  mirrored.layers.set(streetReflectionLayer);
  const clipping = new THREE.Plane(new THREE.Vector3(0, 1, 0), -asphaltLevel - .013);
  const lastView = new THREE.Matrix4();
  const lastProjection = new THREE.Matrix4();
  const direction = new THREE.Vector3();
  const ranges = new StaticDrawRanges();
  let lastStreet;
  let lastRevision;
  let lastFrame = -Infinity;

  const uniforms = {
    streetMirrorMap: { value: target.texture },
    streetMirrorView: { value: new THREE.Matrix4() },
    streetMirrorTexel: { value: new THREE.Vector2(1, 1) },
    streetWetness: { value: 0 },
    streetRippleTime: { value: 0 }
  };

  function restrictToWetSurface() {
    const eye = mirrored.position;
    const pad = 6; // Ripple displacement, blur taps and bilinear filtering.
    const { width, height } = target;
    const xLimit = 1 + 2 * pad / width;
    const yLimit = 1 + 2 * pad / height;
    const corners = [[-xLimit, -yLimit], [xLimit, -yLimit], [xLimit, yLimit], [-xLimit, yLimit]];
    const above = corners.map(([x, y]) => direction.set(x, y, 0).unproject(mirrored).y - eye.y);
    if (above.every(value => value >= 0)) return true;
    if (above.every(value => value < 0)) return false;

    const points = [];
    for (const [i, [x, y]] of corners.entries()) {
      const next = (i + 1) % corners.length;
      if (above[i] >= 0) points.push([x, y]);
      if ((above[i] < 0) !== (above[next] < 0)) {
        const alpha = above[i] / (above[i] - above[next]);
        points.push([THREE.MathUtils.lerp(x, corners[next][0], alpha), THREE.MathUtils.lerp(y, corners[next][1], alpha)]);
      }
    }
    const xs = points.map(point => point[0]);
    const ys = points.map(point => point[1]);
    const left = Math.max(0, Math.floor((Math.min(...xs) * .5 + .5) * width) - pad);
    const bottom = Math.max(0, Math.floor((Math.min(...ys) * .5 + .5) * height) - pad);
    const right = Math.min(width, Math.ceil((Math.max(...xs) * .5 + .5) * width) + pad);
    const top = Math.min(height, Math.ceil((Math.max(...ys) * .5 + .5) * height) + pad);
    if (right <= left || top <= bottom) return false;
    target.scissor.set(left, bottom, right - left, top - bottom);
    target.scissorTest = true;
    return true;
  }

  return {
    uniforms,
    resize(width, height) {
      const w = Math.max(1, Math.ceil(width * .60));
      const h = Math.max(1, Math.ceil(height * .60));
      target.setSize(w, h);
      uniforms.streetMirrorTexel.value.set(1 / w, 1 / h);
      lastStreet = null;
    },
    update(renderer, scene, camera, street) {
      uniforms.streetWetness.value = street?.wetness ?? 0;
      if (!street?.wetness) return;
      uniforms.streetRippleTime.value = street.seconds;
      const now = performance.now();
      camera.updateMatrixWorld();
      if (lastStreet === street && lastRevision === street.revision && now - lastFrame < 95
        && lastView.equals(camera.matrixWorld) && lastProjection.equals(camera.projectionMatrix)) return;

      reflectHorizontalCamera(camera, mirrored, asphaltLevel);
      uniforms.streetMirrorView.value.multiplyMatrices(mirrored.projectionMatrix, mirrored.matrixWorldInverse);
      target.scissorTest = false;
      // All wet surfaces are above the reflected eye when the viewer is above the road.
      // A ray pointing down from that eye cannot be sampled by those surfaces.
      if (mirrored.position.y < asphaltLevel - .01 && !restrictToWetSurface()) return;
      const previous = renderer.getRenderTarget();
      const planes = renderer.clippingPlanes;
      const autoShadow = renderer.shadowMap.autoUpdate;
      const shadowUpdate = renderer.shadowMap.needsUpdate;
      renderer.clippingPlanes = [clipping];
      renderer.shadowMap.autoUpdate = renderer.shadowMap.needsUpdate = false;
      try {
        ranges.apply(street.staticDraws, mirrored, { target, clippingPlane: clipping });
        renderer.setRenderTarget(target);
        renderer.render(scene, mirrored);
      } finally {
        ranges.restore();
        renderer.setRenderTarget(previous);
        renderer.clippingPlanes = planes;
        renderer.shadowMap.autoUpdate = autoShadow;
        renderer.shadowMap.needsUpdate = shadowUpdate;
      }
      lastStreet = street;
      lastRevision = street.revision;
      lastFrame = now;
      lastView.copy(camera.matrixWorld);
      lastProjection.copy(camera.projectionMatrix);
    }
  };
}

export function shadeWetAsphalt(shader, uniforms, puddle = false) {
  Object.assign(shader.uniforms, uniforms);
  shader.vertexShader = 'varying vec3 asphaltPoint;\n' + shader.vertexShader.replace('#include <begin_vertex>', `
    #include <begin_vertex>
    asphaltPoint = (modelMatrix * vec4(transformed, 1.0)).xyz;
  `);
  shader.fragmentShader = `
    varying vec3 asphaltPoint;
    uniform sampler2D streetMirrorMap;
    uniform mat4 streetMirrorView;
    uniform vec2 streetMirrorTexel;
    uniform float streetWetness;
    uniform float streetRippleTime;

    vec3 wetAsphalt(vec3 base) {
      vec4 projected = streetMirrorView * vec4(asphaltPoint, 1.0);
      if (streetWetness < .01 || projected.w <= 0.0) return base;
      vec2 uv = projected.xy / projected.w * .5 + .5;
      vec2 grain = ${puddle ? 'asphaltPoint.xz' : 'floor(asphaltPoint.xz * 14.0) / 14.0'};
      float waves = sin(grain.y * 13.0 + grain.x * 3.0 - streetRippleTime * 3.3);
      float crosswind = sin(grain.x * 21.0 + grain.y * 8.0 + streetRippleTime * 2.2);
      ${puddle ? `
        vec2 cell = fract(asphaltPoint.xz * 2.6) - .5;
        float phase = fract(streetRippleTime * .87 + dot(floor(asphaltPoint.xz * 2.6), vec2(.137, .273)));
        float ring = sin((length(cell) - phase * .66) * 39.0)
          * exp(-abs(length(cell) - phase * .66) * 13.0) * (1.0 - phase);
        uv += (.28 * vec2(waves, crosswind) + cell * ring * 1.05) * streetMirrorTexel;
      ` : `uv += vec2(.62 * waves + .20 * crosswind, crosswind * .16) * streetMirrorTexel * streetWetness;`}
      if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) return base;
      vec2 blur = ${puddle ? 'vec2(.44, .28)' : 'vec2(1.2, .45)'} * streetMirrorTexel;
      vec3 reflection = texture2D(streetMirrorMap, uv).rgb * .64;
      reflection += .18 * (texture2D(streetMirrorMap, uv + blur).rgb + texture2D(streetMirrorMap, uv - blur).rgb);
      vec3 eye = normalize(cameraPosition - asphaltPoint);
      float grazing = pow(1.0 - max(0.0, eye.y), 2.2);
      float film = .74 + .26 * smoothstep(-.60, .65, sin(grain.x * .71 + grain.y * .96) + .31 * crosswind);
      return mix(base, reflection * vec3(.74, .84, .95),
        ${puddle ? 'mix(.30, .96, grazing) * (.83 + .17 * streetWetness)' : 'streetWetness * film * mix(.28, .71, grazing)'});
    }
  ` + shader.fragmentShader.replace('#include <opaque_fragment>', `
    outgoingLight = wetAsphalt(outgoingLight);
    ${puddle ? 'diffuseColor.a *= mix(.68, 1.0, streetWetness);' : ''}
    #include <opaque_fragment>
  `);
}

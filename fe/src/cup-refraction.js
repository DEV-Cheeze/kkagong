import { Box3, FramebufferTexture, Matrix4, Vector2, Vector3, Vector4 } from './vendor/three.module.min.js';

const maxShift = 13;
const copyPadding = maxShift + 1;
const copyBlock = 32;

function copyExtent(size, needed, limit) {
  if (size >= needed && size <= limit && size < needed * 2) return size;
  return Math.min(limit, Math.ceil(needed / copyBlock) * copyBlock);
}

export function createCupRefraction(target) {
  const frame = new FramebufferTexture(1, 1);
  const uniforms = {
    cupRefractionFrame: { value: frame },
    cupRefractionEnabled: { value: false },
    cupProjection: { value: new Vector2() },
    cupViewport: { value: new Vector2() },
    cupCopyOrigin: { value: new Vector2() }
  };
  const boundsCache = new WeakMap();
  const viewProjection = new Matrix4();
  const localProjection = new Matrix4();
  const corner = new Vector4();
  let copyWidth;
  let copyHeight;
  let view;
  let capturedStage;

  function projectMeshes(camera, meshes) {
    const { width, height } = target;
    let left = width, bottom = height, right = 0, top = 0;
    viewProjection.multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse);
    for (const { geometry, matrixWorld } of meshes) {
      const position = geometry.getAttribute('position');
      let cached = boundsCache.get(geometry);
      if (cached?.position !== position) {
        cached = { position, version: -1, box: new Box3() };
        boundsCache.set(geometry, cached);
      }
      const version = position.isInterleavedBufferAttribute ? position.data.version : position.version;
      if (cached.version !== version) {
        cached.box.setFromBufferAttribute(position);
        cached.version = version;
      }
      const { min, max } = cached.box;
      localProjection.multiplyMatrices(viewProjection, matrixWorld);
      let xMin = Infinity, yMin = Infinity, xMax = -Infinity, yMax = -Infinity;
      let outside = 0b111111;
      let crossesNear = false;
      for (let i = 0; i < 8; i++) {
        corner.set(i & 1 ? max.x : min.x, i & 2 ? max.y : min.y, i & 4 ? max.z : min.z, 1).applyMatrix4(localProjection);
        const { x, y, z, w } = corner;
        outside &= (x < -w ? 1 : 0) | (x > w ? 2 : 0) | (y < -w ? 4 : 0) | (y > w ? 8 : 0) |
          (z < -w ? 16 : 0) | (z > w ? 32 : 0);
        if (z < -w || w <= 0) crossesNear = true;
        else {
          xMin = Math.min(xMin, x / w);
          xMax = Math.max(xMax, x / w);
          yMin = Math.min(yMin, y / w);
          yMax = Math.max(yMax, y / w);
        }
      }
      // Only reject the bounds if every corner is outside the same clip plane.
      if (outside) continue;
      if (crossesNear) {
        // A near-plane intersection can project outside the original corners.
        left = bottom = 0;
        right = width;
        top = height;
        break;
      }
      left = Math.min(left, Math.floor((xMin + 1) * width / 2) - copyPadding);
      right = Math.max(right, Math.ceil((xMax + 1) * width / 2) + copyPadding);
      bottom = Math.min(bottom, Math.floor((yMin + 1) * height / 2) - copyPadding);
      top = Math.max(top, Math.ceil((yMax + 1) * height / 2) + copyPadding);
    }
    left = Math.max(0, left);
    bottom = Math.max(0, bottom);
    right = Math.min(width, right);
    top = Math.min(height, top);
    if (right <= left || top <= bottom) return false;

    copyWidth = copyExtent(frame.image.width, right - left, width);
    copyHeight = copyExtent(frame.image.height, top - bottom, height);
    uniforms.cupCopyOrigin.value.set(Math.min(left, width - copyWidth), Math.min(bottom, height - copyHeight));
    return true;
  }

  return {
    uniforms,
    begin(camera, meshes) {
      view = meshes.length && projectMeshes(camera, meshes) ? camera : undefined;
      capturedStage = undefined;
      const projection = camera.projectionMatrix.elements;
      uniforms.cupProjection.value.set(projection[0], projection[5]);
      uniforms.cupViewport.value.set(target.width, target.height);
    },
    end() {
      view = undefined;
      uniforms.cupRefractionEnabled.value = false;
    },
    bind(renderer, camera, stage) {
      const active = view === camera && renderer.getRenderTarget() === target;
      uniforms.cupRefractionEnabled.value = active;
      if (!active || stage === capturedStage) return;
      if (frame.image.width !== copyWidth || frame.image.height !== copyHeight) {
        frame.dispose();
        frame.image.width = copyWidth;
        frame.image.height = copyHeight;
        frame.needsUpdate = true;
      }
      // Freeze the view behind each interface before drawing any of that interface's meshes.
      renderer.state.activeTexture(renderer.getContext().TEXTURE0);
      renderer.copyFramebufferToTexture(frame, uniforms.cupCopyOrigin.value);
      capturedStage = stage;
    }
  };
}

export function shadeCupRefraction(shader, capture, { ior, distance, absorption }) {
  Object.assign(shader.uniforms, capture.uniforms, {
    cupOptics: { value: new Vector2(1 / ior, distance) },
    cupAbsorption: { value: new Vector3(...absorption) }
  });
  shader.fragmentShader = `
    uniform sampler2D cupRefractionFrame;
    uniform bool cupRefractionEnabled;
    uniform vec2 cupProjection;
    uniform vec2 cupViewport;
    uniform vec2 cupCopyOrigin;
    uniform vec2 cupOptics;
    uniform vec3 cupAbsorption;
  ` + shader.fragmentShader.replace('#include <opaque_fragment>', `
    if (cupRefractionEnabled) {
      ivec2 cupSize = textureSize(cupRefractionFrame, 0);
      vec3 ray = isOrthographic ? vec3(0.0, 0.0, -1.0) : -normalize(vViewPosition);
      vec3 bent = refract(ray, normal, cupOptics.x);
      vec2 projectedScale = cupProjection * cupViewport * .5;
      float viewDepth = isOrthographic ? 1.0 : max(.16, vViewPosition.z);
      vec2 shift = clamp((bent.xy - ray.xy) * (cupOptics.y / viewDepth) * projectedScale,
        vec2(-${maxShift}.0), vec2(${maxShift}.0));
      ivec2 behindPixel = clamp(ivec2(gl_FragCoord.xy) - ivec2(cupCopyOrigin) + ivec2(round(shift)), ivec2(0), cupSize - 1);
      vec4 behind = texelFetch(cupRefractionFrame, behindPixel, 0);
      float chord = .27 + .73 * clamp(dot(-ray, normal), 0.0, 1.0);
      vec3 through = behind.rgb * exp(-cupAbsorption * chord);
      float cover = diffuseColor.a;
      diffuseColor.a = cover + behind.a * (1.0 - cover);
      outgoingLight = (outgoingLight * cover + through * (1.0 - cover)) / max(.0001, diffuseColor.a);
    }
    #include <opaque_fragment>
  `);
}

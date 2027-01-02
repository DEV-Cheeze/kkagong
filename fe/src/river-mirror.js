import * as THREE from './vendor/three.module.min.js';

const forward = new THREE.Vector3();
const up = new THREE.Vector3();

export function reflectHorizontalCamera(camera, mirrored, level) {
  mirrored.position.setFromMatrixPosition(camera.matrixWorld);
  mirrored.position.y = 2 * level - mirrored.position.y;
  camera.getWorldDirection(forward);
  forward.y *= -1;
  up.setFromMatrixColumn(camera.matrixWorld, 1);
  up.y *= -1;
  mirrored.up.copy(up);
  mirrored.lookAt(forward.add(mirrored.position));
  mirrored.near = camera.near;
  mirrored.far = camera.far;
  mirrored.projectionMatrix.copy(camera.projectionMatrix);
  mirrored.projectionMatrixInverse.copy(camera.projectionMatrixInverse);
  mirrored.updateMatrixWorld();
}

export function createRiverMirror() {
  const target = new THREE.WebGLRenderTarget(1, 1, { stencilBuffer: false });
  const mirrored = new THREE.PerspectiveCamera();
  const clipping = [new THREE.Plane(new THREE.Vector3(0, 1, 0))];
  const lastView = new THREE.Matrix4();
  const lastProjection = new THREE.Matrix4();
  let previous;
  let frame = -1;
  const material = new THREE.ShaderMaterial({
    glslVersion: THREE.GLSL3,
    transparent: true,
    uniforms: {
      mirrorMap: { value: target.texture },
      mirrorView: { value: new THREE.Matrix4() },
      phase: { value: 0 },
      roughness: { value: 1 },
      shoreTint: { value: new THREE.Color() },
      surfaceMap: { value: null },
      nightMap: { value: null },
      nightMix: { value: 0 },
      surfaceTint: { value: new THREE.Color() },
      surfaceOpacity: { value: 0 }
    },
    vertexShader: `
      uniform mat4 mirrorView;
      in float shoreDistance;
      out vec4 reflected;
      out vec3 world;
      out vec2 surfaceUV;
      out float distanceFromBank;
      void main() {
        vec4 point = modelMatrix * vec4(position, 1.0);
        world = point.xyz;
        surfaceUV = uv;
        distanceFromBank = shoreDistance;
        reflected = mirrorView * point;
        gl_Position = projectionMatrix * viewMatrix * point;
      }`,
    fragmentShader: `
      uniform sampler2D mirrorMap;
      uniform float phase;
      uniform float roughness;
      uniform vec3 shoreTint;
      uniform sampler2D surfaceMap;
      uniform sampler2D nightMap;
      uniform float nightMix;
      uniform vec3 surfaceTint;
      uniform float surfaceOpacity;
      in vec4 reflected;
      in vec3 world;
      in vec2 surfaceUV;
      in float distanceFromBank;
      layout(location = 0) out vec4 waterColor;
      layout(location = 1) out vec4 waterNormal;
      layout(location = 2) out vec4 waterEmission;
      void main() {
        vec3 ray = normalize(cameraPosition - world);
        float fresnel = pow(1.0 - clamp(ray.y, 0.0, 1.0), 3.0);
        vec2 uv = reflected.xy / reflected.w * 0.5 + 0.5;
        vec2 ripple = vec2(
          sin(world.z * 3.1 + world.x * .65 - phase) + .42 * sin(world.z * 6.7 - phase * 1.5),
          sin(world.z * 1.9 - world.x * .82 + phase * .78)
        );
        uv += ripple * vec2(.008, .004) * roughness;
        vec4 reflection = texture(mirrorMap, clamp(uv, .002, .998));
        vec2 edge = min(uv, 1.0 - uv);
        float coverage = smoothstep(0.0, .014, min(edge.x, edge.y));
        float reflectionOpacity = mix(.23, .91, fresnel) * reflection.a * coverage;
        vec3 color = reflection.rgb * vec3(.69, .86, .93);
        // Lift only the dark base of the reflection by the banks. Preserve lights and the midstream mirror.
        float shoreMix = 1.0 - smoothstep(.38, 6.0, distanceFromBank);
        float luminance = dot(color, vec3(.2126, .7152, .0722));
        float floorLight = max(0.0, 1.0 - luminance / max(.001, dot(shoreTint, vec3(.2126, .7152, .0722))));
        color += shoreTint * (shoreMix * floorLight);
        vec4 surface = mix(texture(surfaceMap, surfaceUV), texture(nightMap, surfaceUV), nightMix);
        float baseOpacity = surface.a * surfaceOpacity * (1.0 - reflectionOpacity);
        float opacity = reflectionOpacity + baseOpacity;
        waterColor = vec4((color * reflectionOpacity + surface.rgb * surfaceTint * baseOpacity) /
          max(.001, opacity), opacity);
        waterNormal = vec4(0.0);
        waterEmission = vec4(0.0);
      }`
  });

  return {
    material,
    resize(width, height) {
      target.setSize(Math.ceil(width * .75), Math.ceil(height * .75));
      previous = undefined;
    },
    update(renderer, camera, water) {
      const settings = water.riverMirror;
      const base = water.material;
      material.uniforms.surfaceMap.value = base.map;
      material.uniforms.nightMap.value = base.dayNight.map.value;
      material.uniforms.nightMix.value = base.dayNight.blend.value;
      material.uniforms.surfaceTint.value.copy(base.color);
      material.uniforms.surfaceOpacity.value = base.opacity;
      material.uniforms.phase.value = settings.phase;
      material.uniforms.roughness.value = settings.roughness;
      material.uniforms.shoreTint.value.copy(settings.shoreTint);
      camera.updateMatrixWorld();
      if (previous === water && frame === settings.frame &&
          lastView.equals(camera.matrixWorld) && lastProjection.equals(camera.projectionMatrix)) return;

      reflectHorizontalCamera(camera, mirrored, settings.level);
      material.uniforms.mirrorView.value.multiplyMatrices(mirrored.projectionMatrix, mirrored.matrixWorldInverse);

      const oldClipping = renderer.clippingPlanes;
      const oldTarget = renderer.getRenderTarget();
      const shadowUpdate = renderer.shadowMap.needsUpdate;
      const waterVisible = settings.body.visible;
      clipping[0].constant = -settings.level;
      settings.body.visible = false;
      renderer.clippingPlanes = clipping;
      renderer.shadowMap.needsUpdate = false;
      try {
        renderer.setRenderTarget(target);
        renderer.render(settings.scene, mirrored);
      } finally {
        settings.body.visible = waterVisible;
        renderer.clippingPlanes = oldClipping;
        renderer.shadowMap.needsUpdate = shadowUpdate;
        renderer.setRenderTarget(oldTarget);
      }
      previous = water;
      frame = settings.frame;
      lastView.copy(camera.matrixWorld);
      lastProjection.copy(camera.projectionMatrix);
    }
  };
}

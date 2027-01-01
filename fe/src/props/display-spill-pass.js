import * as THREE from '../vendor/three.module.min.js';

const vertexShader = `
  varying vec2 spillUv;
  void main() {
    spillUv = uv;
    gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
  }
`;

const fragmentShader = `
  uniform sampler2D spillMap;
  uniform sampler2D frameDepth;
  uniform vec2 frameTexel;
  uniform float spillOpacity;
  varying vec2 spillUv;
  void main() {
    float depth = texture2D(frameDepth, gl_FragCoord.xy * frameTexel).r;
    if (gl_FragCoord.z > depth + .000015) discard;
    vec4 glow = texture2D(spillMap, spillUv);
    gl_FragColor = vec4(sRGBTransferOETF(glow).rgb, glow.a * spillOpacity);
  }
`;

export function createDisplaySpillPass(frameDepth) {
  const frameTexel = { value: new THREE.Vector2() };
  const stage = new THREE.Scene();
  const geometry = new THREE.PlaneGeometry(1, 1);
  const scale = new THREE.Vector3();
  const planes = [];

  function addPlane() {
    const material = new THREE.ShaderMaterial({
      uniforms: { frameDepth, frameTexel, spillMap: { value: null }, spillOpacity: { value: 0 } },
      vertexShader, fragmentShader, transparent: true, blending: THREE.AdditiveBlending,
      depthWrite: false, depthTest: false, toneMapped: false
    });
    const plane = new THREE.Mesh(geometry, material);
    plane.matrixAutoUpdate = false;
    planes.push(plane);
    stage.add(plane);
    return plane;
  }

  return {
    compile(renderer, camera) {
      if (!planes.length) addPlane();
      renderer.compile(stage, camera);
    },
    render(renderer, camera, glows) {
      renderer.getDrawingBufferSize(frameTexel.value);
      frameTexel.value.set(1 / frameTexel.value.x, 1 / frameTexel.value.y);
      for (const [index, glow] of glows.entries()) {
        const plane = planes[index] ?? addPlane();
        const { width, height } = glow.geometry.parameters;
        plane.matrix.copy(glow.matrixWorld).scale(scale.set(width, height, 1));
        plane.matrixWorldNeedsUpdate = true;
        plane.material.uniforms.spillMap.value = glow.material.map;
        plane.material.uniforms.spillOpacity.value = glow.material.opacity;
        plane.visible = true;
      }
      for (let i = glows.length; i < planes.length; i++) planes[i].visible = false;

      const autoClear = renderer.autoClear;
      renderer.autoClear = false;
      try {
        renderer.render(stage, camera);
      } finally {
        renderer.autoClear = autoClear;
      }
    }
  };
}

import * as THREE from '../vendor/three.module.min.js';
import { toCreasedNormals } from '../vendor/BufferGeometryUtils.js';
import { canvasTexture, plane } from '../scene-mesh.js';

const finishes = {
  silver: {
    color: '#c4ccd5', metalness: .92, roughness: .29, envMapIntensity: 1.58,
    glow: '#c7e7ff', rays: '#e5f4ff', center: '#f8fcff', size: .045, opacity: .68, period: 6000,
    glints: [[1, .91, 420], [-1, .61, 3130]]
  },
  gold: {
    color: '#f5b94f', metalness: .91, roughness: .235, envMapIntensity: 1.70,
    glow: '#ffcd63', rays: '#ffe394', center: '#fff9df', size: .058, opacity: .88, period: 4200,
    glints: [[1, .91, 320], [-1, .66, 1610], [1, .25, 2910]]
  },
  'rose-gold': {
    color: '#e7a596', metalness: .90, roughness: .27, envMapIntensity: 1.61,
    glow: '#ffb79f', rays: '#ffdfd0', center: '#fff7f2', size: .049, opacity: .74, period: 5650,
    glints: [[1, .88, 640], [-1, .58, 2980]]
  }
};
const sparkleTextures = new Map();
let environment;

function metalEnvironment() {
  const light = new THREE.Vector3(-.70, .57, -.44).normalize();
  const fill = new THREE.Vector3(.46, .61, .64).normalize();
  const rim = new THREE.Vector3(.76, .05, -.64).normalize();
  const direction = new THREE.Vector3();
  const map = canvasTexture(256, 128, ctx => {
    const image = ctx.createImageData(ctx.canvas.width, ctx.canvas.height);
    for (let y = 0; y < image.height; y++) {
      const pitch = (.5 - (y + .5) / image.height) * Math.PI;
      const horizontal = Math.cos(pitch);
      for (let x = 0; x < image.width; x++) {
        const yaw = ((x + .5) / image.width - .5) * Math.PI * 2;
        direction.set(Math.cos(yaw) * horizontal, Math.sin(pitch), Math.sin(yaw) * horizontal);
        const highlight = Math.max(0, direction.dot(light)) ** 11;
        const softFill = Math.max(0, direction.dot(fill)) ** 5;
        const edgeLight = Math.max(0, direction.dot(rim)) ** 22;
        const shine = Math.min(1, highlight + .61 * softFill + .46 * edgeLight);
        const luminance = 119 + 32 * (.5 + .5 * direction.y) + 103 * shine;
        image.data.set([luminance, luminance, luminance, 255], (y * image.width + x) * 4);
      }
    }
    ctx.putImageData(image, 0, 0);
  });
  map.mapping = THREE.EquirectangularReflectionMapping;
  map.wrapS = THREE.RepeatWrapping;
  map.magFilter = map.minFilter = THREE.LinearFilter;
  map.userData.linearPixels = true;
  return map;
}

export function createMetalMaterial(finish) {
  const { color, metalness, roughness, envMapIntensity } = finishes[finish];
  environment ??= metalEnvironment();
  return new THREE.MeshStandardMaterial({
    color, metalness, roughness, envMap: environment, envMapIntensity,
    userData: { smoothLighting: true }
  });
}

export function smoothMetalShell(mesh) {
  const faceNormals = mesh.geometry.getAttribute('normal');
  const positions = mesh.geometry.getAttribute('position');
  const normals = toCreasedNormals(mesh.geometry).getAttribute('normal');
  const normal = new THREE.Vector3();
  // A slight curvature spreads the reflection across the wide metal panels without changing their outline.
  for (let i = 0; i < normals.count; i++) {
    const y = faceNormals.getY(i);
    if (Math.abs(y) > .999) normal.set(0, Math.sign(y), 0);
    else normal.fromBufferAttribute(normals, i);
    normal.x += positions.getX(i) * .48;
    normal.z += positions.getZ(i) * .62;
    normal.normalize();
    normals.setXYZ(i, normal.x, normal.y, normal.z);
  }
}

function sparkleTexture(finish) {
  const { glow, rays, center } = finishes[finish];
  return canvasTexture(32, 32, ctx => {
    const haze = ctx.createRadialGradient(16, 16, 0, 16, 16, 11);
    haze.addColorStop(0, glow + 'a0');
    haze.addColorStop(1, glow + '00');
    ctx.fillStyle = haze;
    ctx.fillRect(0, 0, 32, 32);
    ctx.fillStyle = rays;
    ctx.beginPath();
    ctx.moveTo(16, 3);
    ctx.lineTo(18, 14);
    ctx.lineTo(26, 16);
    ctx.lineTo(18, 18);
    ctx.lineTo(16, 29);
    ctx.lineTo(14, 18);
    ctx.lineTo(6, 16);
    ctx.lineTo(14, 14);
    ctx.closePath();
    ctx.fill();
    ctx.fillStyle = center;
    ctx.fillRect(14, 14, 4, 4);
  });
}

export function createMetalSparkles(parent, width, height, finish, { device, sizeScale = 1, edgeOffset = .003 }) {
  const { glints, size, opacity, period } = finishes[finish];
  if (!sparkleTextures.has(finish)) sparkleTextures.set(finish, sparkleTexture(finish));
  const edge = width / 2 + edgeOffset;
  const meshes = glints.map(([side, atHeight, delay]) => {
    const material = new THREE.MeshBasicMaterial({
      map: sparkleTextures.get(finish), side: THREE.DoubleSide, transparent: true, depthWrite: false, toneMapped: false
    });
    const mesh = plane(parent, material, edge * side, height * atHeight, -.001, size * sizeScale, size * sizeScale);
    mesh.name = `${device}-${finish}-sparkle`;
    mesh.visible = false;
    mesh.raycast = () => {};
    return { mesh, delay };
  });
  let startedAt;
  return {
    update(now, motion) {
      if (motion) startedAt ??= now;
      const elapsed = motion ? (now - startedAt) % period : 0;
      for (const { mesh, delay } of meshes) {
        const time = elapsed - delay;
        const pulse = THREE.MathUtils.smoothstep(time, 0, 150) * (1 - THREE.MathUtils.smoothstep(time, 235, 510));
        mesh.visible = pulse > 0;
        mesh.material.opacity = opacity * pulse;
        mesh.scale.setScalar(.65 + .35 * pulse);
      }
    },
    dispose() {
      for (const { mesh } of meshes) {
        mesh.geometry.dispose();
        mesh.material.dispose();
      }
    }
  };
}

import * as THREE from './vendor/three.module.min.js';

export const ceramicShadowTint = [1, .95, .87];
const shadowMaterials = new WeakMap();
const { smoothstep } = THREE.MathUtils;

export function shadeSurface(mesh, sample) {
  const points = mesh.geometry.getAttribute('position');
  const normals = mesh.geometry.getAttribute('normal');
  const shades = new Float32Array(points.count);
  for (let i = 0; i < shades.length; i++) {
    shades[i] = sample(points.getX(i), points.getY(i), points.getZ(i), normals.getY(i));
  }
  mesh.geometry.setAttribute('ceramicShadow', new THREE.BufferAttribute(shades, 1));
  const original = mesh.material;
  if (!shadowMaterials.has(original)) {
    const shaded = original.clone();
    shaded.userData.ceramicShadow = true;
    shadowMaterials.set(original, shaded);
  }
  mesh.material = shadowMaterials.get(original);
}

export function shadeCeramicCup(bowl, saucer, handle, { foot, base, lip, plate }) {
  const bowlHeight = lip - base;
  shadeSurface(bowl, (x, y, z, normalY) => {
    const lower = 1 - smoothstep(y, base, base + bowlHeight * .70);
    return lower * (.36 + .10 * smoothstep(-normalY, .06, .84));
  });

  const angle = handle?.rotation.y ?? 0;
  const cos = Math.cos(angle), sin = Math.sin(angle);
  const handleReach = Math.min(foot * 1.76, plate * .88);
  shadeSurface(saucer, (x, y, z, normalY) => {
    const radius = Math.hypot(x, z);
    const contact = .43 * (1 - smoothstep(radius, foot * .97, plate * .94));
    const underside = .16 * smoothstep(radius, plate * .58, plate * .95)
      * (1 - smoothstep(normalY, -.18, .68));
    const distanceToHandle = Math.hypot(x * cos - z * sin - handleReach, (x * sin + z * cos) * 1.48);
    const underHandle = handle ? .19 * (1 - smoothstep(distanceToHandle, .006, plate * .38)) : 0;
    return Math.min(.55, contact + underside + underHandle);
  });

  if (handle) {
    shadeSurface(handle, (x, y, z, normalY) => {
      const attached = .19 * (1 - smoothstep(x, foot * 1.53, plate));
      const lower = .09 * (1 - smoothstep(y, base + bowlHeight * .32, base + bowlHeight * .75));
      return attached + lower + .14 * smoothstep(-normalY, .05, .85);
    });
  }
}

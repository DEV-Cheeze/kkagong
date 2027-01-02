import { Box3, MathUtils, Matrix4, Sphere, Vector3 } from './vendor/three.module.min.js';
import { shadeSurface } from './ceramic-shadows.js';
import { captureCasters, projectShadowTile, rasterizeShadowTile } from './shadow-raster.js';

const gridSize = 112;
const fillDirections = [new Vector3(.45, .87, .32).normalize(), new Vector3(-.46, .82, -.32).normalize()];
const canShade = mesh => mesh.castShadow && mesh.material.isMeshLambertMaterial && !mesh.material.transparent;

export function shadeCafePlant(plant) {
  const casters = captureCasters([plant], canShade, true);
  const { center, radius } = new Box3().setFromObject(plant).getBoundingSphere(new Sphere());
  const extent = 2 * radius + .12;
  const maps = fillDirections.map(direction => {
    const right = new Vector3(direction.z, 0, -direction.x).normalize();
    const up = new Vector3().crossVectors(direction, right);
    const projection = projectShadowTile(new Matrix4(), { center, width: extent, height: extent }, direction, right, up);
    const depths = new Float32Array(gridSize * gridSize).fill(-Infinity);
    rasterizeShadowTile(casters, projection, 0, depths, gridSize, gridSize);
    return { projection, depths };
  });

  const point = new Vector3();
  const projected = new Vector3();
  plant.traverse(mesh => {
    if (!mesh.isMesh || !canShade(mesh)) return;
    mesh.geometry = mesh.geometry.clone();
    shadeSurface(mesh, (x, y, z) => {
      point.set(x, y, z).applyMatrix4(mesh.matrixWorld);
      let shade = 0;
      for (const { projection, depths } of maps) {
        projected.copy(point).applyMatrix4(projection);
        const x = projected.x * gridSize - .5;
        const y = projected.y * gridSize - .5;
        const col = Math.floor(x);
        const row = Math.floor(y);
        for (let dy = -1; dy <= 2; dy++) for (let dx = -1; dx <= 2; dx++) {
          const u = MathUtils.clamp(col + dx, 0, gridSize - 1);
          const v = MathUtils.clamp(row + dy, 0, gridSize - 1);
          const gap = depths[v * gridSize + u] - projected.z;
          const weight = (1 - .5 * Math.abs(col + dx - x)) * (1 - .5 * Math.abs(row + dy - y));
          shade += weight * MathUtils.smoothstep(gap, .035, .106) * (1 - MathUtils.smoothstep(gap, .29, .78));
        }
      }
      return shade * .055;
    });
  });
}

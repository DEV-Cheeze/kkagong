import * as THREE from './vendor/three.module.min.js';

const pageSize = 768 * 3;
const padding = .002;

export function captureStaticDraws(groups) {
  const draws = [];
  const point = new THREE.Vector3();
  for (const group of groups) {
    group.updateWorldMatrix(true, true);
    group.traverse(mesh => {
      if (!mesh.isMesh || !mesh.frustumCulled || Array.isArray(mesh.material)) return;
      const { geometry, matrixWorld } = mesh;
      if (!geometry.boundingBox) geometry.computeBoundingBox();
      const bounds = geometry.boundingBox.clone().applyMatrix4(matrixWorld).expandByScalar(padding);
      const position = geometry.attributes.position;
      const indices = geometry.index?.array;
      const count = indices?.length ?? position.count;
      const pages = [];
      if (count > pageSize) {
        for (let start = 0; start < count; start += pageSize) {
          const end = Math.min(count, start + pageSize);
          const pageBounds = new THREE.Box3();
          for (let i = start; i < end; i++) {
            pageBounds.expandByPoint(point.fromBufferAttribute(position, indices ? indices[i] : i));
          }
          pages.push({ start, end, bounds: pageBounds.applyMatrix4(matrixWorld).expandByScalar(padding) });
        }
      }
      draws.push({ mesh, bounds, pages });
    });
  }
  return draws;
}

export class StaticDrawRanges {
  frustum = new THREE.Frustum();
  projection = new THREE.Matrix4();
  viewportCrop = new THREE.Matrix4();
  clipCorner = new THREE.Vector3();
  hidden = [];
  trimmed = [];

  apply(draws, camera, { target, keepShadowCasters = false, clippingPlane } = {}) {
    this.projection.multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse);
    if (target?.scissorTest) {
      const { width, height, scissor: { x, y, z: w, w: h } } = target;
      this.viewportCrop.set(
        width / w, 0, 0, (width - w - 2 * x) / w,
        0, height / h, 0, (height - h - 2 * y) / h,
        0, 0, 1, 0,
        0, 0, 0, 1
      );
      this.projection.premultiply(this.viewportCrop);
    }
    this.frustum.setFromProjectionMatrix(this.projection);
    const intersects = bounds => {
      if (clippingPlane) {
        const { min, max } = bounds;
        const { x, y, z } = clippingPlane.normal;
        this.clipCorner.set(x >= 0 ? max.x : min.x, y >= 0 ? max.y : min.y, z >= 0 ? max.z : min.z);
        if (clippingPlane.distanceToPoint(this.clipCorner) < 0) return false;
      }
      return this.frustum.intersectsBox(bounds);
    };
    for (const { mesh, bounds, pages } of draws) {
      if ((keepShadowCasters && mesh.castShadow) || !mesh.visible || !mesh.parent?.visible || !mesh.layers.test(camera.layers)) continue;
      if (!intersects(bounds)) {
        this.hide(mesh, camera);
        continue;
      }
      if (!pages.length) continue;
      const first = pages.findIndex(page => intersects(page.bounds));
      if (first === -1) {
        this.hide(mesh, camera);
        continue;
      }
      const last = pages.findLastIndex(page => intersects(page.bounds));
      if (first === 0 && last === pages.length - 1) continue;
      // Trim only the ends. Drawing the middle in its existing order preserves
      // shared vertices, transparent blending and coplanar depth ties.
      const range = mesh.geometry.drawRange;
      const start = Math.max(range.start, pages[first].start);
      const end = Math.min(range.start + range.count, pages[last].end);
      this.trimmed.push({ range, start: range.start, count: range.count });
      range.start = start;
      range.count = Math.max(0, end - start);
    }
  }

  hide(mesh, camera) {
    this.hidden.push({ mesh, mask: mesh.layers.mask });
    mesh.layers.mask &= ~camera.layers.mask;
  }

  restore() {
    for (const { mesh, mask } of this.hidden) mesh.layers.mask = mask;
    for (const { range, start, count } of this.trimmed) {
      range.start = start;
      range.count = count;
    }
    this.hidden.length = this.trimmed.length = 0;
  }
}

import * as THREE from '../vendor/three.module.min.js';

export const displayCaseGlass = new THREE.MeshLambertMaterial({
  color: '#e6f2f4', transparent: true, depthWrite: false, opacity: .63,
  userData: {
    glassFresnel: { base: .023, edge: .29, power: 4 },
    glassReflection: true
  }
});

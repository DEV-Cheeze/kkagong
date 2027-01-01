import * as THREE from '../vendor/three.module.min.js';
import { addMesh, canvasTexture, groupAt, plane, randomFrom, roundedBlock, roundedShape } from '../scene-mesh.js';
import { steelEnvironment } from './cafe-steel.js';

function boxFinish() {
  const grain = canvasTexture(64, 64, ctx => {
    const random = randomFrom(631);
    const pixels = ctx.createImageData(64, 64);
    for (let i = 0; i < pixels.data.length; i += 4) {
      const bump = 182 + 51 * random();
      pixels.data.set([bump, bump, bump, 255], i);
    }
    ctx.putImageData(pixels, 0, 0);
  });
  grain.colorSpace = THREE.NoColorSpace;
  grain.wrapS = grain.wrapT = THREE.RepeatWrapping;
  grain.repeat.set(5, 5);
  grain.magFilter = grain.minFilter = THREE.LinearFilter;
  return new THREE.MeshPhysicalMaterial({
    color: '#233745', metalness: .28, roughness: .58, roughnessMap: grain,
    envMap: steelEnvironment(), envMapIntensity: .59, clearcoat: .24, clearcoatRoughness: .38,
    userData: { smoothLighting: true, counterShadow: true }
  });
}

function paperFinish() {
  const emboss = canvasTexture(96, 96, ctx => {
    ctx.fillStyle = '#a4a4a4';
    ctx.fillRect(0, 0, 96, 96);
    ctx.fillStyle = '#c5c5c5';
    for (let y = 2; y < 96; y += 5) for (let x = 2; x < 96; x += 5) {
      ctx.fillRect(x + (y % 2), y, 1, 1);
    }
    ctx.strokeStyle = '#7f7f7f';
    ctx.strokeRect(4.5, 4.5, 87, 87);
  });
  emboss.colorSpace = THREE.NoColorSpace;
  return new THREE.MeshStandardMaterial({ color: '#f2ead9', metalness: 0, roughness: .93, bumpMap: emboss,
    bumpScale: .0012, side: THREE.DoubleSide });
}

export function buildCafeNapkinBox(parent) {
  const model = groupAt(parent);
  model.name = 'cafe-counter-napkin-box';
  const coat = boxFinish();
  const lip = roundedShape(.453, .312, .036);
  lip.holes.push(roundedShape(.422, .281, .024));
  const shell = new THREE.ExtrudeGeometry(lip, {
    depth: .206, bevelEnabled: true, bevelSegments: 3, bevelThickness: .005, bevelSize: .004, curveSegments: 8
  });
  shell.rotateX(-Math.PI / 2).translate(0, .020, 0);
  addMesh(model, shell, coat, 0, 0, 0);
  roundedBlock(model, coat, 0, .020, 0, .444, .026, .304, .032);
  roundedBlock(model, '#1d2227', 0, .006, 0, .419, .012, .283, .027);

  const paper = paperFinish();
  const random = randomFrom(7501);
  for (let sheet = 0; sheet < 15; sheet++) {
    const geometry = new THREE.PlaneGeometry(.357 + .015 * random(), .245 + .016 * random(), 12, 7);
    const points = geometry.attributes.position;
    for (let i = 0; i < points.count; i++) {
      const x = points.getX(i), y = points.getY(i);
      const top = Math.max(0, y / .132);
      const position = x / .192;
      const curl = sheet === 0 ? .028 : .007;
      points.setXYZ(i, x * (1 - .055 * top ** 5), y - .008 * top * Math.abs(position) ** 6,
        top * top * (curl + position * .009) + Math.sin(x * 24 + sheet) * .0025 * top);
    }
    geometry.computeVertexNormals();
    const napkin = addMesh(model, geometry, paper, (random() - .5) * .016,
      .151 + .011 * random(), .111 - sheet * .0157, sheet < 3);
    napkin.rotation.set(.026 + random() * .075, 0, (random() - .5) * .060);
  }

  const print = canvasTexture(76, 73, ctx => {
    ctx.fillStyle = '#e9e6d9';
    ctx.fillRect(0, 0, 76, 73);
    ctx.strokeStyle = '#b1ada0';
    ctx.strokeRect(4.5, 4.5, 67, 64);
    ctx.strokeStyle = '#586974';
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.moveTo(24, 36); ctx.lineTo(24, 18); ctx.lineTo(44, 18); ctx.lineTo(51, 25);
    ctx.lineTo(51, 36); ctx.closePath();
    ctx.moveTo(44, 19); ctx.lineTo(44, 26); ctx.lineTo(50, 26);
    ctx.stroke();
    ctx.fillStyle = '#495863';
    ctx.textAlign = 'center';
    ctx.font = 'bold 11px sans-serif';
    ctx.fillText('NAPKINS', 38, 55);
  });
  plane(model, new THREE.MeshStandardMaterial({ map: print, roughness: .87 }), .010, .121, .161, .104, .096);
}

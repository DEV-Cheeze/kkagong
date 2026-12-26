import * as THREE from '../vendor/three.module.min.js';
import { box, canvasTexture, groupAt, horizontalPlane, mapped, plane, rod, roundedBlock } from '../scene-mesh.js';
import { sourceLight } from '../my-room-lamps.js';

export function laptop(parent, rig) {
  const casework = groupAt(parent, .018, 1.093, .023, -.115);
  roundedBlock(casework, '#919a9d', 0, .017, 0, 1.013, .033, .658, .055);
  roundedBlock(casework, '#cad1ce', 0, .036, 0, 1.016, .021, .658, .051);
  rod(casework, '#636e72', [-.357, .049, -.301], [.357, .049, -.301], .021, 8, false);
  for (const z of [-.197, -.103, -.044]) {
    box(casework, '#495257', -.507, .020, z, .006, .011, .041, false);
  }
  for (const x of [-.379, .379]) {
    box(casework, '#a8b1af', x, .052, -.300, .119, .036, .048, false);
  }
  const keyboard = canvasTexture(115, 71, ctx => {
    ctx.fillStyle = '#ccd1ce';
    ctx.fillRect(0, 0, 115, 71);
    ctx.fillStyle = '#858e90';
    ctx.fillRect(5, 4, 105, 36);
    for (let row = 0; row < 5; row++) for (let col = 0; col < 14; col++) {
      if (row === 4 && col > 3 && col < 10) continue;
      const x = 6 + col * 7.3;
      const y = 5 + row * 7;
      ctx.fillStyle = '#282d31';
      ctx.fillRect(Math.round(x), y, 6, 6);
      ctx.fillStyle = '#adb5b3';
      ctx.fillRect(Math.round(x) + 2, y + 2, 1, 1);
    }
    ctx.fillStyle = '#282d31';
    ctx.fillRect(35, 33, 43, 6);
    ctx.fillStyle = '#a3acab';
    ctx.fillRect(35, 47, 45, 20);
    ctx.fillStyle = '#c3cbca';
    ctx.fillRect(36, 48, 43, 18);
  });
  horizontalPlane(casework, mapped(keyboard), 0, .047, .001, .954, .581);

  const lid = groupAt(casework, 0, .058, -.299);
  lid.rotation.x = -.234;
  roundedBlock(lid, '#aab2b1', 0, .313, 0, 1.012, .042, .638, .041).rotation.x = Math.PI / 2;
  roundedBlock(lid, '#242b30', 0, .314, .024, .984, .017, .612, .032).rotation.x = Math.PI / 2;
  const wallpaper = canvasTexture(111, 66, ctx => {
    ctx.fillStyle = '#071c23';
    ctx.fillRect(0, 0, 111, 66);
    const panels = [
      ['#123e44', [[0, 63], [31, 30], [72, 23], [99, 66]]],
      ['#23575d', [[14, 66], [32, 30], [71, 24], [67, 66]]],
      ['#153139', [[70, 22], [110, 10], [111, 66], [67, 66]]],
      ['#744923', [[10, 62], [30, 31], [43, 27], [25, 52]]],
      ['#b87940', [[17, 50], [30, 30], [105, 2], [83, 18], [39, 34]]],
      ['#e8b776', [[29, 35], [42, 27], [103, 4], [74, 23], [34, 41]]],
      ['#ffe3a9', [[31, 33], [38, 28], [104, 3], [79, 19], [35, 35]]],
      ['#fff5cf', [[34, 31], [42, 28], [78, 18], [51, 29], [35, 34]]]
    ];
    for (const [color, corners] of panels) {
      ctx.fillStyle = color;
      ctx.beginPath();
      ctx.moveTo(...corners[0]);
      for (const point of corners.slice(1)) ctx.lineTo(...point);
      ctx.closePath();
      ctx.fill();
    }
  });
  const screen = new THREE.MeshBasicMaterial({ map: wallpaper, toneMapped: false });
  plane(lid, screen, 0, .317, .034, .928, .538);
  box(lid, '#818d8f', 0, .605, .033, .023, .012, .005, false);
  for (const x of [-.195, .195]) {
    sourceLight(rig, lid, [x, .249, .048], {
      color: '#8ce2fb', power: .37, reach: 1.55, angle: 1.15, aim: [0, -.39, 1]
    });
  }
  lid.updateWorldMatrix(true, true);
  return new THREE.Box3().setFromObject(lid);
}

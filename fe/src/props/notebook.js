import * as THREE from '../vendor/three.module.min.js';
import { addMesh, batch, canvasTexture, cylinder, groupAt, roundedBlock } from '../scene-mesh.js';
import { createPaperBook, pageDepth } from './paper-book.js';

let art;
const ringCount = 15;
const ring = new THREE.TorusGeometry(.015, .0022, 6, 14);

function linedPage(left, mirror = false) {
  const texture = canvasTexture(128, 184, ctx => {
    if (mirror) {
      ctx.translate(128, 0);
      ctx.scale(-1, 1);
    }
    ctx.fillStyle = '#f8f8ef';
    ctx.fillRect(0, 0, 128, 184);
    ctx.fillStyle = '#aac6d1';
    const leftEdge = left ? 8 : 18;
    const rightEdge = left ? 110 : 120;
    for (let y = 25; y < 172; y += 10) ctx.fillRect(leftEdge, y, rightEdge - leftEdge, 3);
    ctx.fillStyle = '#b9c1c2';
    for (let index = 0; index < ringCount; index++) {
      ctx.fillRect(left ? 118 : 6, 9 + index * 11.6, 4, 2);
    }
  });
  texture.generateMipmaps = true;
  texture.minFilter = THREE.LinearMipmapLinearFilter;
  texture.magFilter = THREE.LinearFilter;
  texture.userData.linearPixels = true;
  return texture;
}

function notebookArt() {
  return {
    cover: canvasTexture(128, 184, ctx => {
      const navy = ctx.createLinearGradient(0, 0, 128, 184);
      navy.addColorStop(0, '#214c6a');
      navy.addColorStop(1, '#0d2f4e');
      ctx.fillStyle = navy;
      ctx.fillRect(0, 0, 128, 184);
      ctx.fillStyle = '#7694a2';
      ctx.fillRect(9, 0, 1, 184);
      ctx.fillStyle = '#f0ebd9';
      ctx.textAlign = 'center';
      ctx.font = 'bold 13px serif';
      ctx.fillText('BLANK', 67, 52);
      ctx.fillText('NOTEBOOK', 67, 66);
      ctx.font = '6px sans-serif';
      ctx.fillText('LINED PAGES', 67, 78);
      ctx.fillRect(57, 85, 20, 1);
      ctx.fillRect(21, 169, 12, 1);
      ctx.fillRect(100, 169, 12, 1);
    }),
    left: [linedPage(true)],
    right: [linedPage(false)],
    turnBack: [linedPage(true, true)]
  };
}

function spiral(bottom) {
  for (let i = 0; i < ringCount; i++) {
    const z = (i / (ringCount - 1) - .5) * (pageDepth - .026);
    addMesh(bottom, ring, '#bac2c2', -.002, .018, z);
  }
}

function pencils(parent) {
  const accessories = groupAt(parent);
  const pencil = groupAt(accessories, .226, .008, .128);
  pencil.name = 'notebook-pencil';
  cylinder(pencil, '#c99965', 0, .019, 0, .008, .027, 6, .001);
  cylinder(pencil, '#28272a', 0, .004, 0, .002, .008, 8, .0006);
  cylinder(pencil, '#315c85', 0, .102, 0, .008, .139, 6);
  cylinder(pencil, '#c7c6b0', 0, .173, 0, .008, .010, 6);
  pencil.rotation.x = -Math.PI / 2;
  const eraser = groupAt(accessories, .226, .009, -.107);
  eraser.name = 'notebook-eraser';
  roundedBlock(eraser, '#eae3d2', 0, 0, 0, .040, .017, .060, .004);
  roundedBlock(eraser, '#8298b0', 0, 0, .002, .042, .018, .031, .003);
  batch(pencil);
  batch(eraser);
  return { dispose() {
    for (const mesh of [...pencil.children, ...eraser.children]) mesh.geometry.dispose();
  } };
}

export function createNotebook(parent, _finish, { preview = false } = {}) {
  art ??= notebookArt();
  return createPaperBook(parent, {
    name: 'notebook', coverColor: '#173c5b', paperColor: '#e1e4dc', art, preview, binding: spiral, stationery: pencils
  });
}

import * as THREE from '../vendor/three.module.min.js';
import { batch, box, canvasTexture, cylinder, groupAt, roundedBlock } from '../scene-mesh.js';
import { createPaperBook, pageDepth } from './paper-book.js';

let art;

function exercisePage(left, version, mirror = false) {
  return canvasTexture(128, 184, ctx => {
    if (mirror) {
      ctx.translate(128, 0);
      ctx.scale(-1, 1);
    }
    ctx.fillStyle = '#f7f3e8';
    ctx.fillRect(0, 0, 128, 184);
    ctx.fillStyle = '#c7dfd5';
    ctx.fillRect(8, 10, 112, 25);
    ctx.fillStyle = '#224942';
    ctx.font = 'bold 10px sans-serif';
    ctx.fillText(left ? 'QUICK REVIEW' : 'PRACTICE', 14, 25);
    ctx.font = 'bold 8px sans-serif';
    ctx.fillText(String(3 + version * 2 + Number(!left)).padStart(2, '0'), 101, 25);
    for (const [index, y] of [47, 87, 127].entries()) {
      ctx.fillStyle = '#327969';
      ctx.fillRect(10, y, 10, 9);
      ctx.fillStyle = '#e5f1e8';
      ctx.fillText(String(index + 1), 13, y + 7);
      ctx.fillStyle = '#879b91';
      ctx.fillRect(26, y + 1, 50 + 8 * ((index + version) % 3), 2);
      ctx.fillRect(26, y + 7, 47, 2);
      ctx.fillStyle = '#bac7bd';
      ctx.fillRect(26, y + 19, 82, 1);
      ctx.fillRect(26, y + 25, 82, 1);
    }
    ctx.fillStyle = '#bac7bd';
    ctx.fillRect(11, 169, 28, 1);
  });
}

function workbookArt() {
  return {
    cover: canvasTexture(128, 184, ctx => {
      ctx.fillStyle = '#13594f';
      ctx.fillRect(0, 0, 128, 184);
      ctx.fillStyle = '#d5e4d4';
      ctx.fillRect(8, 10, 112, 164);
      ctx.fillStyle = '#194b42';
      ctx.fillRect(8, 112, 112, 62);
      ctx.fillStyle = '#287869';
      ctx.beginPath();
      ctx.arc(120, 112, 48, Math.PI, Math.PI * 1.5);
      ctx.lineTo(120, 112);
      ctx.fill();
      ctx.fillStyle = '#8dbcb0';
      ctx.beginPath();
      ctx.arc(120, 112, 29, Math.PI, Math.PI * 1.5);
      ctx.lineTo(120, 112);
      ctx.fill();
      ctx.fillStyle = '#224c43';
      ctx.font = 'bold 8px sans-serif';
      ctx.fillText('DAILY STUDY', 16, 28);
      ctx.font = 'bold 18px sans-serif';
      ctx.fillText('PRACTICE', 15, 56);
      ctx.fillText('BOOK', 15, 76);
      ctx.fillStyle = '#a8d1c2';
      ctx.font = 'bold 8px sans-serif';
      ctx.fillText('EXERCISES', 17, 153);
    }),
    left: [0, 1, 2].map(version => exercisePage(true, version)),
    right: [0, 1, 2].map(version => exercisePage(false, version)),
    turnBack: [0, 1, 2].map(version => exercisePage(true, version, true))
  };
}

function ballpoint(parent) {
  const holder = groupAt(parent);
  holder.name = 'workbook-ballpoint';
  const pen = groupAt(holder);
  cylinder(pen, '#a6afb4', 0, .012, 0, .008, .022, 12, .001);
  cylinder(pen, '#2b393d', 0, .046, 0, .009, .045, 12, .008);
  cylinder(pen, '#3c6c68', 0, .120, 0, .009, .104, 12);
  cylinder(pen, '#adb7b9', 0, .174, 0, .007, .008, 12);
  box(pen, '#a1b5b4', .009, .151, 0, .006, .037, .005);
  batch(pen);
  pen.rotation.x = -Math.PI / 2;
  return {
    update(opened) {
      const travel = Math.sin(Math.PI * opened);
      holder.position.set(THREE.MathUtils.lerp(.117, .226, opened), THREE.MathUtils.lerp(.043, .010, opened) + .026 * travel,
        THREE.MathUtils.lerp(.087, .107, opened));
      holder.rotation.y = THREE.MathUtils.lerp(-.15, .04, opened);
    },
    dispose() {
      for (const mesh of pen.children) mesh.geometry.dispose();
    }
  };
}

export function createWorkbook(parent, _finish, { preview = false } = {}) {
  art ??= workbookArt();
  return createPaperBook(parent, {
    name: 'workbook', coverColor: '#215d52', paperColor: '#e0ded1', art, preview,
    binding(bottom) {
      roundedBlock(bottom, '#245348', .001, .015, 0, .011, .026, pageDepth + .005, .004);
    },
    stationery: ballpoint
  });
}

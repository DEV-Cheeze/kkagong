import { MathUtils } from '../vendor/three.module.min.js';
import { canvasTexture } from '../scene-mesh.js';

const width = 128;
const height = 96;
const workspaceFrames = new Map();
const charges = new Map();
const windowSteps = 16;
export const workspaceCycleMs = 7200;
export const chargingFrames = 12;

function wallpaper(ctx, accent) {
  const gradient = ctx.createLinearGradient(0, 0, width, height);
  gradient.addColorStop(0, '#173444');
  gradient.addColorStop(.48, '#4e536f');
  gradient.addColorStop(1, accent);
  ctx.fillStyle = gradient;
  ctx.fillRect(0, 0, width, height);
  ctx.fillStyle = '#d9e8f3';
  ctx.fillRect(6, 5, 11, 1);
  ctx.fillRect(114, 5, 8, 2);
}

export function tabletWorkspace(elapsed, motion) {
  const time = elapsed % workspaceCycleMs;
  const progress = motion ? MathUtils.smoothstep(time, 850, 1490) * (1 - MathUtils.smoothstep(time, 5050, 5690)) : 1;
  const frame = Math.round(progress * windowSteps);
  if (!workspaceFrames.has(frame)) workspaceFrames.set(frame, canvasTexture(width, height, ctx => {
    wallpaper(ctx, '#345f71');
    ctx.fillStyle = '#253e50';
    ctx.beginPath();
    ctx.roundRect(43, 81, 42, 9, 3);
    ctx.fill();
    ctx.fillStyle = '#83acac';
    ctx.fillRect(49, 83, 5, 5);
    ctx.fillStyle = '#aec5db';
    ctx.fillRect(61, 83, 6, 5);
    ctx.fillStyle = '#a698b7';
    ctx.fillRect(74, 83, 5, 5);
    if (!frame) return;

    const openness = frame / windowSteps;
    const scale = .08 + .92 * openness;
    ctx.translate(64, 85 - 68 * openness);
    ctx.scale(scale, scale);
    ctx.globalAlpha = Math.min(1, openness * 3);
    ctx.fillStyle = '#1b2d3a66';
    ctx.beginPath();
    ctx.roundRect(-44, 2, 90, 61, 5);
    ctx.fill();
    ctx.fillStyle = '#a5bac7';
    ctx.beginPath();
    ctx.roundRect(-45, 0, 90, 60, 4);
    ctx.fill();
    ctx.fillStyle = '#526f82';
    ctx.fillRect(-37, 4, 17, 2);
    ctx.fillRect(31, 5, 5, 1);
    ctx.fillStyle = '#dbe5e9';
    ctx.fillRect(-41, 11, 82, 45);
    ctx.fillStyle = '#b7cbd3';
    ctx.fillRect(-41, 11, 19, 45);
    ctx.fillStyle = '#8ca7b4';
    for (const y of [19, 27, 35]) ctx.fillRect(-37, y, 10, 2);
    ctx.fillStyle = '#a4bbc7';
    for (const [y, length] of [[24, 29], [31, 43], [38, 38], [45, 21]]) {
      ctx.fillRect(-15, y, length, 2);
    }
  }));
  return workspaceFrames.get(frame);
}

export function tabletCharging(frame) {
  if (!charges.has(frame)) charges.set(frame, canvasTexture(width, height, ctx => {
    wallpaper(ctx, '#194d50');
    const pulse = .5 + .5 * Math.sin(frame * 2 * Math.PI / chargingFrames);
    ctx.fillStyle = '#152b38';
    ctx.beginPath();
    ctx.roundRect(31, 26, 66, 45, 8);
    ctx.fill();
    ctx.strokeStyle = '#9bdac8';
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.roundRect(46, 39, 33, 17, 4);
    ctx.stroke();
    ctx.fillStyle = '#9bdac8';
    ctx.fillRect(81, 44, 3, 6);
    ctx.fillStyle = '#55c699';
    ctx.fillRect(49, 42, 16 + Math.round(pulse * 7), 11);
    ctx.fillStyle = '#d3ffdd';
    ctx.beginPath();
    ctx.moveTo(65, 34);
    ctx.lineTo(58, 47);
    ctx.lineTo(64, 47);
    ctx.lineTo(61, 59);
    ctx.lineTo(71, 44);
    ctx.lineTo(64, 44);
    ctx.fill();
  }));
  return charges.get(frame);
}

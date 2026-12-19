import { canvasTexture } from './cafe-map.js';

const size = 48;
const poseRows = { focus: 0, idle: 1, read: 2, break: 3 };

export function createAvatarFrames(sheet) {
  const frames = new Map();
  return (pose, angle) => {
    const key = [pose, angle].join('/');
    if (!frames.has(key)) {
      frames.set(key, canvasTexture(size, size, ctx => {
        ctx.drawImage(sheet, angle * size, poseRows[pose] * size, size, size, 0, 0, size, size);
      }));
    }
    return frames.get(key);
  };
}

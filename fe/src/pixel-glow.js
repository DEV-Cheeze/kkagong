import { canvasTexture } from './cafe-map.js';

export function radialGlow(size, inner, edge = inner, falloffPower = 2.3) {
  const half = (size - 1) / 2;
  return canvasTexture(size, size, ctx => {
    for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
      const radius = Math.hypot(x - half, y - half) / half;
      if (radius >= 1) continue;
      const falloff = Math.round((1 - radius) ** falloffPower * 48) / 48;
      if (!falloff) continue;
      const rgb = inner.map((channel, i) => Math.round(channel + (edge[i] - channel) * radius));
      ctx.fillStyle = `rgba(${rgb.join(',')},${falloff})`;
      ctx.fillRect(x, y, 1, 1);
    }
  });
}

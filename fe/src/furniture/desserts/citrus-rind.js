import { canvasTexture, mapped, randomFrom } from '../../scene-mesh.js';

export function citrusRind(color, shadow, highlight, seed) {
  const texture = canvasTexture(64, 64, ctx => {
    const random = randomFrom(seed);
    const tone = ctx.createLinearGradient(0, 64, 64, 0);
    tone.addColorStop(0, shadow);
    tone.addColorStop(.44, color);
    tone.addColorStop(1, highlight);
    ctx.fillStyle = tone;
    ctx.fillRect(0, 0, 64, 64);
    for (let i = 0; i < 280; i++) {
      ctx.fillStyle = i % 3 ? shadow : highlight;
      ctx.globalAlpha = .09 + random() * .22;
      const pore = .38 + random() * .65;
      ctx.fillRect(random() * 64, random() * 64, pore, pore);
    }
  });
  return mapped(texture, '#ffffff', { flatShading: false });
}

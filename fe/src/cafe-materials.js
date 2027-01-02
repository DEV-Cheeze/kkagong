import { canvasTexture, randomFrom } from './scene-mesh.js';

export const ink = {
  base: '#8b6b54', lowerBase: '#b08c70', trim: '#b5a086',
  cream: '#fff2d7', white: '#fff6e3', tableRim: '#a38c73', tableEdge: '#dfcdb1',
  welt: '#9d866e', metal: '#6d5c4d', metalLight: '#b8a58c', dark: '#40362f',
  lightWood: '#d7a074', wood: '#b98056', woodDark: '#80563e', woodLight: '#edbc89',
  seat: '#e7d3b1', seatTan: '#ce9a70',
  glassFrame: '#7f7968', glassLight: '#d5ccb5'
};

export function leafTexture(palette) {
  return canvasTexture(20, 12, ctx => {
    const profile = [[0,1],[0,2],[1,3],[2,4],[2,4],[3,5],[3,5],[3,5],[4,5],[4,5],[4,4],[4,4],[4,3],[4,3],[4,2],[5,2],[5,1],[5,1],[6,0],[6,0]];
    for (let x = 0; x < profile.length; x++) {
      const [top, height] = profile[x];
      ctx.fillStyle = palette[0];
      ctx.fillRect(x, top, 1, height + 2);
      if (height) {
        ctx.fillStyle = palette[(x * 7 % 13) < 4 ? 2 : 1];
        ctx.fillRect(x, top + 1, 1, height);
      }
      if (height > 2 && x % 3 !== 0) {
        ctx.fillStyle = palette[2];
        ctx.fillRect(x, top + 2, 1, 1);
      }
    }
    ctx.fillStyle = palette[0];
    ctx.fillRect(2, 6, 11, 1);
    ctx.fillStyle = palette[2];
    ctx.fillRect(5, 5, 5, 1);
    ctx.fillRect(9, 6, 7, 1);
  });
}

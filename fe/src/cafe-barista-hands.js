import { DoubleSide, MeshBasicMaterial } from './vendor/three.module.min.js';
import { canvasTexture, plane } from './scene-mesh.js';

export function createBaristaHands(parent, name) {
  const map = canvasTexture(11, 9, ctx => {
    ctx.fillStyle = '#624536'; ctx.fillRect(2, 1, 7, 7); ctx.fillRect(8, 3, 2, 4);
    ctx.fillStyle = '#ebddbe'; ctx.fillRect(1, 4, 3, 4);
    ctx.fillStyle = '#c88f6c'; ctx.fillRect(4, 3, 5, 4);
    ctx.fillStyle = '#f5d5ad'; ctx.fillRect(4, 2, 4, 4); ctx.fillRect(8, 4, 1, 2);
  });
  const material = new MeshBasicMaterial({ map, alphaTest: .5, side: DoubleSide, toneMapped: false });
  return [-1, 1].map(side => {
    const hand = plane(parent, material, 0, 0, 0, .156, .126);
    hand.scale.x = side;
    hand.name = name;
    hand.visible = false;
    return hand;
  });
}

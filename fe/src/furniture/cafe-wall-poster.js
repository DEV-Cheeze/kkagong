import { box, canvasTexture, groupAt, mapped, plane } from '../scene-mesh.js';
import { drawMatchaPosterArt } from './cafe-matcha-poster-art.js';

const width = 256;
const height = 352;

function line(ctx, text, y, font, color = '#292620') {
  ctx.fillStyle = color;
  ctx.font = font;
  ctx.textAlign = 'center';
  ctx.fillText(text, width / 2, y);
}

function rounded(ctx, x, y, w, h, radius, fill) {
  ctx.beginPath();
  ctx.roundRect(x, y, w, h, radius);
  ctx.fillStyle = fill;
  ctx.fill();
}

function matchaLatte(ctx) {
  ctx.fillStyle = '#f3f0e9'; ctx.fillRect(0, 0, width, height);
  ctx.strokeStyle = '#53633d'; ctx.lineWidth = 4;
  ctx.strokeRect(12, 12, width - 24, height - 24);
  line(ctx, 'Iced', 54, 'italic bold 24px Georgia, serif', '#59623d');
  line(ctx, 'Matcha Latte', 93, 'bold 31px Georgia, serif', '#2f452b');
  drawMatchaPosterArt(ctx, 72, 108);
  ctx.fillStyle = '#98a377'; ctx.fillRect(32, 282, width - 64, 3);
  line(ctx, 'Order from', 306, 'bold 18px sans-serif', '#2f452b');
  line(ctx, 'the menu board', 328, 'bold 18px sans-serif', '#2f452b');
}

function bakery(ctx) {
  ctx.fillStyle = '#edd5a8'; ctx.fillRect(0, 0, width, height);
  ctx.fillStyle = '#a14d36'; ctx.fillRect(9, 9, width - 18, height - 18);
  ctx.strokeStyle = '#eccf9a'; ctx.lineWidth = 1; ctx.strokeRect(17.5, 17.5, width - 35, height - 35);
  line(ctx, '까공 베이커리', 56, 'bold 20px sans-serif', '#fce6bb');
  line(ctx, 'Baked', 118, 'bold 65px Georgia, serif', '#fff2d0');
  line(ctx, 'Daily', 180, 'italic bold 66px Georgia, serif', '#fff2d0');
  for (let i = -1; i <= 1; i++) {
    ctx.save(); ctx.translate(128 + i * 52, 242 + Math.abs(i) * 7); ctx.rotate(i * .19);
    rounded(ctx, -23, -16, 46, 35, 9, i === -1 ? '#563321' : '#bc7950');
    rounded(ctx, -22, -18, 44, 30, 8, i === -1 ? '#70452b' : '#e8b471');
    rounded(ctx, -17, -14, 33, 20, 5, i === -1 ? '#805438' : '#cc9054');
    rounded(ctx, -11, -10, 22, 2, 1, '#fff1c37c');
    ctx.restore();
  }
  line(ctx, 'FINANCIERS', 305, 'bold 19px Georgia, serif', '#fce6bb');
}

function ad(ctx) {
  ctx.fillStyle = '#f3e7cd'; ctx.fillRect(0, 0, width, height);
  ctx.strokeStyle = '#6a4b36'; ctx.lineWidth = 4;
  ctx.strokeRect(13, 13, width - 26, height - 26);
  ctx.strokeStyle = '#b8966b'; ctx.lineWidth = 2;
  ctx.strokeRect(23, 23, width - 46, height - 46);

  ctx.save(); ctx.translate(89, 40); ctx.scale(3, 3);
  const rect = (color, x, y, w, h) => {
    ctx.fillStyle = color;
    ctx.fillRect(x, y, w, h);
  };
  const edge = '#684434';
  rect('#aa8b6c', 10, 1, 2, 3);
  rect('#aa8b6c', 8, 4, 2, 4);
  rect('#aa8b6c', 14, 4, 2, 4);
  rect('#aa8b6c', 16, 1, 2, 3);
  rect(edge, 20, 13, 6, 8);
  rect('#d4ad7a', 21, 14, 4, 6);
  rect('#f3e7cd', 21, 16, 2, 3);
  rect(edge, 3, 10, 19, 13);
  rect(edge, 5, 23, 15, 2);
  rect('#deb574', 4, 12, 17, 10);
  rect('#edd0a0', 5, 14, 4, 7);
  rect('#b48957', 17, 15, 4, 7);
  rect('#835037', 4, 11, 17, 3);
  rect('#a5754b', 6, 11, 11, 1);
  rect('#aa8359', 1, 25, 24, 2);
  rect(edge, 4, 27, 18, 2);
  ctx.restore();

  line(ctx, '광고', 196, '900 60px sans-serif', '#513627');
  line(ctx, '구함', 262, '900 60px sans-serif', '#513627');
  ctx.fillStyle = '#b8966b'; ctx.fillRect(55, 282, 146, 3);
  line(ctx, '까공', 310, 'bold 18px sans-serif', '#735237');
}

const designs = [matchaLatte, bakery, ad];
const paperWidths = [.83, .66, .63];

export function buildCafeWallPoster(parent, index, angle) {
  const paper = groupAt(parent);
  paper.rotation.z = angle;
  paper.name = ['matcha-latte-poster', 'bakery-poster', 'advertising-poster'][index];
  const w = paperWidths[index];
  const h = w * height / width;
  box(paper, '#b5a797', 0, 0, .005, w, h, .009, false).castShadow = true;
  const texture = canvasTexture(width, height, designs[index]);
  const print = plane(paper, mapped(texture), 0, 0, .011, w, h);
  print.receiveShadow = true;
  for (const x of [-1, 1]) box(paper, '#bca27c', x * (w / 2 - .045), h / 2 - .025, .018, .056, .021, .009, false);
}

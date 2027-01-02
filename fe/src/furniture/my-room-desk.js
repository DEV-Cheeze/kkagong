import { Box3 } from '../vendor/three.module.min.js';
import { batch, box, canvasTexture, cylinder, groupAt, horizontalPlane, mapped, randomFrom, rod, roundedBlock } from '../scene-mesh.js';
import { buildDeskLamp } from '../my-room-lamps.js';
import { bookPile } from './my-room-books.js';

export function buildDesk(work, top) {
  roundedBlock(work, '#936048', 0, top.y - .056, 0, 2.846, .112, top.depth, .058);
  box(work, '#ae7957', 0, top.y - .045, top.depth / 2, 2.734, .025, .019, false);
  const woodGrain = canvasTexture(99, 47, ctx => {
    const rand = randomFrom(8183);
    ctx.fillStyle = '#a36d4e';
    ctx.fillRect(0, 0, 99, 47);
    for (let i = 0; i < 52; i++) {
      ctx.fillStyle = i % 3 ? '#9b654a' : '#ab7454';
      ctx.fillRect(Math.floor(rand() * 99), Math.floor(rand() * 47), 4 + Math.floor(rand() * 23), 1);
    }
  });
  horizontalPlane(work, mapped(woodGrain), 0, top.y + .001, 0, 2.731, 1.24);
  for (const z of [-.531, .533]) roundedBlock(work, '#634534', -1.276, .502, z, .104, 1.004, .104, .019);
  box(work, '#77503b', -.384, .922, -.513, 1.88, .209, .100);
  roundedBlock(work, '#563b31', .984, .504, -.018, .836, 1.008, 1.256, .040);
  for (let i = 0; i < 4; i++) {
    const y = .137 + i * .235;
    roundedBlock(work, i % 2 === 0 ? '#694738' : '#704a3b', .979, y, .615, .743, .218, .059, .025);
    const handle = cylinder(work, '#b9b3ab', .979, y + .023, .654, .036, .038, 8, .029);
    handle.rotation.x = Math.PI / 2;
  }
}

export function buildDeskAccessories(accessories, rig, top) {
  bookPile(accessories, -.997, 1.092, -.37, ['#b19786', '#dbb363', '#7d9b8a'], .62, .378);
  bookPile(accessories, .870, 1.093, -.012, ['#bfb49b'], .365, .274);
  rod(accessories, '#ba784b', [1.126, 1.104, -.098], [1.237, 1.104, .185], .016, 6);
  rod(accessories, '#e4bb65', [1.205, 1.104, -.121], [1.309, 1.104, .153], .013, 6);

  const fixture = buildDeskLamp(groupAt(accessories, 1.101, top.y, -.358), rig);
  const obstacles = [];
  accessories.updateWorldMatrix(true, true);
  accessories.traverseVisible(mesh => {
    if (mesh.isMesh) obstacles.push(new Box3().setFromObject(mesh));
  });
  accessories.userData.tabletopObstacles = obstacles;
  batch(accessories);
  return fixture;
}

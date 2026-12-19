import * as THREE from './vendor/three.module.min.js';
import { addMesh, box, canvasTexture, cylinder, groupAt, mapped, plane, rod } from './cafe-map.js';
import { face, paving, reflectedGlass, surface, textPanel, tintGlass, translucentGlass } from './street-materials.js';
import { raisedBed } from './street-foliage.js';
import { pane } from './street-architecture.js';

export const parkingSite = { alleyX: 3.59, frontZ: 17.17, stairHead: 12.95, canopyEnd: 19.62, backZ: 39.30 };
const limestone = '#eeebe1';
const support = '#f4f0e7';
const trim = '#bab4a8';
const shadow = '#655c51';
const glazingFrame = '#67706e';
const lobbyFloor = .144;
const garageName = '공영주차장';

// The two vertical edges let the stone stringer and the glass under it meet the slope without stairs in their silhouettes.
function panel(parent, material, x1, x2, low1, low2, high1, high2, z) {
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute([
    x1, low1, z, x1, high1, z, x2, high2, z, x2, low2, z
  ], 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute([1,0,1,1,0,1,0,0], 2));
  geometry.setIndex([0,1,2,0,2,3]);
  geometry.computeVertexNormals();
  return addMesh(parent, geometry, material, 0, 0, 0, false);
}

function rail(parent, glass, x1, x2, y1, y2, z, count) {
  const dx = (x2 - x1) / count;
  const dy = (y2 - y1) / count;
  for (let i = 0; i <= count; i++) {
    const x = x1 + dx * i;
    const y = y1 + dy * i;
    box(parent, '#777064', x, y + .47, z, .047, .96, .056, false);
    if (i === count) continue;
    panel(parent, glass, x + .025, x + dx - .025, y + .089, y + dy + .089,
      y + .906, y + dy + .906, z + .012);
  }
  for (const [height, width, ink] of [[.958,.032,'#c0b7a3'],[.091,.028,'#77786e']]) {
    rod(parent, ink, [x1,y1 + height,z],[x2,y2 + height,z],width,6,false);
  }
}

function streetStair(town, glass, stone, stairGlass) {
  const front = parkingSite.frontZ + .015;
  const flights = [
    { x1: parkingSite.stairHead, y1: 4.34, x2: 16.30, y2: 2.39, steps: 12 },
    { x1: 16.30, y1: 2.39, x2: 18.03, y2: 2.39, steps: 1 },
    { x1: 18.03, y1: 2.39, x2: 21.43, y2: .145, steps: 13 }
  ];
  for (const { x1, y1, x2, y2, steps } of flights) {
    panel(town, stone, x1, x2, Math.max(.125, y1 - .78), Math.max(.128, y2 - .78), y1, y2, front);
    rod(town, limestone, [x1,y1,front-.013],[x2,y2,front-.013],.046,6,false);
    rail(town, glass, x1, x2, y1, y2, front - .034, Math.max(2, Math.round((x2 - x1) / .80)));
    const dx = (x2 - x1) / steps;
    const dy = (y2 - y1) / steps;
    for (let i = 0; i < steps; i++) {
      const y = y1 + dy * (i + .5);
      box(town, limestone, x1 + dx * (i + .5), y - .048, front + .98, dx + .025, .104, 1.92, false);
      if (dy) box(town, trim, x1 + dx * (i + 1), y + dy * .37, front + .98, .042, -dy + .02, 1.90, false);
    }
    const panels = Math.ceil((x2 - x1) / .77);
    for (let n = 0; n < panels; n++) {
      const a = x1 + n / panels * (x2 - x1);
      const b = x1 + (n + 1) / panels * (x2 - x1);
      const top = Math.max(.17, y1 + n / panels * (y2 - y1) - .79);
      const nextTop = Math.max(.17, y1 + (n + 1) / panels * (y2 - y1) - .79);
      if (top < .22 && nextTop < .22) continue;
      panel(town, stairGlass[n % stairGlass.length], a + .036, b - .035, .164, .164, top, nextTop, front + .081);
      box(town, glazingFrame, a, (top + .165) / 2, front + .07, .058, top - .165, .053, false);
    }
    rod(town, glazingFrame, [x1,.159,front+.069],[x2,.159,front+.069],.039,5,false);
  }
  rod(town, glazingFrame, [13.01,1.16,front + .072],[17.71,1.16,front + .072],.034,5,false);
}

function ribbon(parent, glass, x1, x2, bottom, top, z, count, transparent = false) {
  const width = x2 - x1;
  const dx = width / count;
  const y = (bottom + top) / 2;
  const h = top - bottom;
  if (!transparent) box(parent, '#484b47', (x1 + x2) / 2, y, z + .022, width, h, .064, false);
  for (let i = 0; i < count; i++) {
    const pane = face(parent, glass[(i + Math.floor(i / 4)) % glass.length], x1 + (i + .5) * dx, y, z - .016, dx - .033, h - .055);
    if (transparent) pane.renderOrder = 7;
    box(parent, glazingFrame, x1 + i * dx, y, z - .020, .033, h, .038, false);
  }
  if (transparent) box(parent, glazingFrame, x2, y, z - .020, .033, h, .038, false);
  box(parent, trim, (x1 + x2) / 2, bottom, z - .026, width, .067, .086, false);
  box(parent, '#776e61', (x1 + x2) / 2, top, z - .024, width, .046, .057, false);
}

function stoneSlab(town, stone, underside, x1, x2, z1, z2, lower, upper) {
  const x = (x1 + x2) / 2;
  const z = (z1 + z2) / 2;
  const h = upper - lower;
  const w = x2 - x1;
  const d = z2 - z1;
  const y = (lower + upper) / 2;
  box(town, limestone, x, y, z, w, h, d, false);
  face(town, stone, x, y, z1 - .007, w, h);
  face(town, stone, x1 - .007, y, z, d, h, Math.PI / 2);
  face(town, stone, x2 + .007, y, z, d, h, -Math.PI / 2);
  const ceiling = plane(town, underside, x, lower - .005, z, w, d);
  ceiling.rotation.x = Math.PI / 2;
  box(town, trim, x, lower + .020, z1 -.022, w, .042, .054, false);
  box(town, '#b3afa5', x1 -.020, lower + .020, z, .044, .042, d, false);
}

function garageLettering(text, width, height, size, { centered = false, lit = false } = {}) {
  return canvasTexture(width, height, ctx => {
    ctx.font = 'bold ' + size + 'px "Noto Sans KR", "Malgun Gothic", sans-serif';
    ctx.textBaseline = 'middle';
    ctx.textAlign = centered ? 'center' : 'left';
    const x = centered ? width / 2 : 2;
    for (const [i, line] of text.entries()) {
      const y = height * (i + .5) / text.length;
      if (!lit) {
        ctx.fillStyle = '#9a8770';
        ctx.fillText(line, x + 2, y + 2, width - 6);
      }
      ctx.fillStyle = lit ? '#ffffff' : '#382f27';
      ctx.fillText(line, x, y, width - 6);
    }
  });
}

function garageSigns(parent, lamps, x, y, z) {
  const letters = garageLettering([garageName], 143, 28, 25, { centered: true });
  face(parent, mapped(letters, '#ffffff', { alphaTest: .49 }), x, y + .014, z, 4.04, .57);
  const litLetters = garageLettering([garageName], 143, 28, 25, { centered: true, lit: true });
  lamps.circuit('parking-sign', 'sign').sign(parent, litLetters, x, y + .014, z, 4.04, .57);
  const notice = garageLettering(['· 서초구시설관리공단', '· 거주자우선주차제 시행주차장'], 156, 32, 12);
  face(parent, mapped(notice, '#ffffff', { alphaTest: .49 }), x - 3.19, y + .025, z + .005, 2.22, .47);
  const logo = mapped(canvasTexture(37, 36, ctx => {
    ctx.fillStyle = '#514a40';
    ctx.fillRect(0, 0, 37, 36);
    ctx.strokeStyle = '#e6d8bd';
    ctx.lineWidth = 1.4;
    ctx.beginPath();
    ctx.moveTo(5, 23);
    ctx.lineTo(11, 15);
    ctx.lineTo(16, 23);
    ctx.lineTo(16, 12);
    ctx.lineTo(23, 7);
    ctx.lineTo(29, 22);
    ctx.stroke();
    ctx.fillStyle = '#eadfc9';
    ctx.fillRect(5, 25, 26, 1);
    ctx.font = '7px sans-serif';
    ctx.fillText('SEOCHO', 5, 32);
  }));
  box(parent, '#4d463c', x + 2.44, y, z + .043, .56, .53, .086, false);
  face(parent, logo, x + 2.44, y, z - .010, .53, .50);
}

function bannerPanel() {
  return mapped(canvasTexture(238, 40, ctx => {
    ctx.fillStyle = '#c1995d';
    ctx.fillRect(0, 0, 238, 40);
    ctx.fillStyle = '#f0cc87';
    ctx.fillRect(2, 2, 234, 36);
    ctx.fillStyle = '#f7eddb';
    ctx.fillRect(4, 4, 230, 32);
    ctx.textBaseline = 'middle';
    ctx.font = 'bold 21px "Noto Sans KR", "Malgun Gothic", sans-serif';
    ctx.fillStyle = '#3e696c';
    ctx.fillText(garageName, 15, 19, 150);
    ctx.fillStyle = '#a4977d';
    for (let row = 0; row < 2; row++) for (let i=0; i<18; i++) ctx.fillRect(13 + i*10, 27 + row*4, 7 - i%3, 1);
    ctx.fillStyle = '#64594d';
    for (let i=0; i<49; i++) if ((i * 13 + Math.floor(i/7))%5 < 3) ctx.fillRect(210 + (i%7)*3, 8 + Math.floor(i/7)*3, 2, 2);
  }));
}

export function bicycle(parent, x, z, rotation, color) {
  const g = groupAt(parent, x, .115, z, rotation);
  for (const wx of [-.41, .42]) {
    const rim = addMesh(g, new THREE.TorusGeometry(.245, .027, 5, 12), '#303939', wx, .268, 0, false);
    rim.rotation.y = .04;
    for (const [endX, endY] of [[-.18, .16], [.20, .12], [.016, -.20]]) {
      rod(g, '#9e9a8e', [wx, .268, 0], [wx + endX, .268 + endY, 0], .010, 4, false);
    }
  }
  for (const [from, to] of [
    [[-.41,.27,0],[-.14,.58,0]], [[-.41,.27,0],[.03,.27,0]], [[-.14,.58,0],[.03,.27,0]],
    [[-.14,.58,0],[.28,.62,0]], [[.03,.27,0],[.28,.62,0]], [[.42,.27,0],[.26,.72,0]]
  ]) rod(g, color, from, to, .023, 5, false);
  box(g, '#3d3c34', -.162, .624, 0, .165, .040, .095, false);
  rod(g, '#41392f', [.26,.71,-.13], [.26,.71,.13], .025, 5, false);
}

export function entranceBench(parent, x, z, yaw) {
  const seat = groupAt(parent, x, .122, z, yaw);
  for (const leg of [-.58,.58]) {
    rod(seat,'#66584c',[leg,.015,-.16],[leg,.43,-.13],.033,5,false);
    rod(seat,'#66584c',[leg,.015,.18],[leg,.83,.23],.035,5,false);
  }
  for (let board=0;board<4;board++) box(seat, board%2 ? '#be8857' : '#d2a26d', 0, .423, -.15+board*.094, 1.39, .060, .086, false);
  for (let board=0;board<3;board++) box(seat, board%2 ? '#ba8558' : '#cc9b68', 0, .549+board*.091, .183+board*.021, 1.39, .079, .039, false);
}

function parkingLobby(town, lamps, recessedGlass, walk, ceiling) {
  const glass = translucentGlass(recessedGlass, .20);
  const entryWall = groupAt(town, 0, 0, 19.965);
  ribbon(entryWall, glass, 5.28, 15.98, .273, 2.41, 0, 9, true);
  for (const x of [7.62,8.23,8.90,9.54]) {
    box(entryWall, '#837666', x, 1.278, -.044, .053, 1.99, .063, false);
    box(entryWall, '#b2a58d', x-.08, 1.055, -.098, .027, .25, .048, false);
  }
  box(entryWall, '#646052', 10.64, 2.045, -.033, 10.71, .046, .056, false);
  face(entryWall, textPanel('안내', '#a58555', '#ede1c6', 40, 23), 8.59, 1.39, -.079, .26, .36);
  const recessedSide = groupAt(town, 4.8, 0, 29.14, Math.PI / 2);
  ribbon(recessedSide, glass, -9.50, 9.05, .32, 2.365, -.043, 16, true);
  box(recessedSide, '#746a5a', 0, 2.045, -.080, 18.59, .055, .062, false);

  // Set the core behind both glazed faces to leave an L-shaped indoor passage.
  box(town, '#ac9a7e', 11.73, 1.44, 30.74, 8.62, 2.62, 15.84, false);
  box(town, shadow, 5.03, 1.43, 20.05, .48, 2.60, .22, false);
  box(town, '#93846f', 16.04, 1.43, 29.27, .17, 2.60, 18.76, false);
  box(town, '#9a8b74', 6.09, 1.43, 38.67, 2.66, 2.60, .16, false);
  box(town, '#a59780', 10.41, ceiling + .065, 29.27, 11.35, .13, 18.72, false);
  surface(town, walk, 10.41, lobbyFloor, 29.27, 11.27, 18.68);
  box(town, trim, 11.72, .28, 22.79, 8.64, .21, .05, false);
  box(town, trim, 7.39, .28, 30.76, .05, .21, 15.86, false);
  for (const x of [7.51, 10.81, 14.05]) box(town, '#a89782', x, 1.43, 22.75, .055, 2.47, .06, false);
  for (const z of [24.18, 29.27, 34.35]) box(town, '#a89782', 7.37, 1.43, z, .06, 2.47, .056, false);
  box(town, '#7e7161', 12.62, 1.23, 22.74, 1.52, 2.14, .09, false);
  box(town, '#b4a48b', 12.62, 1.256, 22.68, 1.41, 2.06, .052, false);
  box(town, '#786c5d', 12.10, 1.10, 22.636, .11, .041, .053, false);
  face(town, textPanel('P  ←', '#5f6c60', '#ede2ca', 48, 17), 8.48, 2.21, 22.704, .60, .21);

  const interior = lamps.circuit('garage-first-floor', 'lobby');
  interior.lobbyWall(town, 11.73, 1.42, 22.81, 8.60, 2.55);
  interior.lobbyWall(town, 7.409, 1.42, 30.74, 15.82, 2.55, Math.PI / 2);
  interior.lobbyWall(town, 6.08, 1.42, 38.58, 2.60, 2.55);
  interior.lobbyWall(town, 15.948, 1.42, 21.41, 2.82, 2.55, Math.PI / 2);
  for (const x of [5.62, 7.27, 8.92, 10.57, 12.22, 13.87, 15.52]) {
    interior.ceiling(town, x, ceiling - .036, 21.30, lobbyFloor + .008, .75);
  }
  for (const z of [23.51, 25.82, 28.13, 30.44, 32.75, 35.06, 37.37]) {
    interior.ceiling(town, 5.97, ceiling - .036, z, lobbyFloor + .008, .75);
  }
  return interior;
}

export function createParkingVisitors(parent, frames, observer) {
  const material = new THREE.MeshBasicMaterial({
    color: '#000000', transparent: true, depthWrite: false, alphaTest: .065, toneMapped: false
  });
  const size = 1.54;
  const sprite = plane(parent, material, 0, 0, 0, size, size);
  sprite.renderOrder = 6;
  sprite.visible = false;
  const passes = [
    { start: 3.5, duration: 7.8, avatar: 'woman', points: [[11.78,20.98], [8.71,20.73], [6.03,20.86], [5.43,22.30]] },
    { start: 27, duration: 6.2, avatar: 'man', points: [[5.69,28.45], [5.64,25.39], [5.72,22.47]] }
  ].map(({ points, ...pass }) => ({
    ...pass, path: new THREE.CatmullRomCurve3(points.map(([x, z]) => new THREE.Vector3(x, lobbyFloor, z)))
  }));
  const footPadding = [0, 0, 1, 5, 6, 5, 1, 0];
  const tangent = new THREE.Vector3();
  let lit = false;
  let time = 0;
  return {
    setLit(value) {
      if (value === lit) return;
      lit = value;
      time = 0;
      sprite.visible = false;
    },
    update(dt) {
      if (!lit) return;
      time = (time + dt) % 54;
      const pass = passes.find(({ start, duration }) => time >= start && time < start + duration);
      sprite.visible = Boolean(pass);
      if (!pass) return;
      const age = time - pass.start;
      const progress = age / pass.duration;
      pass.path.getPointAt(progress, sprite.position);
      pass.path.getTangentAt(progress, tangent);
      const viewAngle = Math.atan2(observer.x - sprite.position.x, observer.z - sprite.position.z);
      const direction = (Math.round((Math.atan2(tangent.x, tangent.z) - viewAngle) * 4 / Math.PI) + 8) % 8;
      const stride = age * Math.PI * 3.6;
      sprite.rotation.set(0, viewAngle, .040 * Math.sin(stride));
      sprite.position.y += size * (.5 - footPadding[direction] / 48) + .038 * Math.abs(Math.sin(stride));
      if (!material.map) material.needsUpdate = true;
      material.map = frames[pass.avatar]('idle', direction);
      material.opacity = .99 * Math.min(1, age / .42, (pass.duration - age) / .42);
    }
  };
}

export function parkingArcade(town, lamps, plants, { walk, brick, glass }) {
  const { alleyX, frontZ, stairHead, canopyEnd, backZ } = parkingSite;
  const groundBottom = 2.780;
  const firstUpperBottom = 6.010;
  const upperEdge = 3.13;
  const frontStone = paving(38215, ['#c6c1b5','#eeeae1','#ece8df','#e6e3d9','#f1eee6'], 12,4,20,8);
  const sideStone = paving(41303, ['#c3c1b5','#e5e2d8','#ebe7dd','#f0ece3'], 23,4,18,8);
  const bandStone = paving(22871, ['#cac5b8','#ece9df','#f1ede4','#e7e5da'], 18,2,16,8);
  const soffit = paving(2291, ['#94928a','#9c998f','#a4a096','#a5a197'], 15,18,9,7,false);
  const stairStone = paving(89311, ['#c3c0b3','#e9e5dc','#ede8dd','#efebe3'], 5,3,18,8);
  const recessedGlass = [
    reflectedGlass(8207, ['#526363','#647c80','#425552','#526462','#9dafaa']),
    reflectedGlass(653, ['#536466','#6e8488','#465656','#536664','#a4b6b1']),
    reflectedGlass(962, ['#4f6265','#617d82','#43585a','#526669','#98aaa6'])
  ];
  const glassRail = tintGlass('#a9c1c4', .49);
  const side = groupAt(town, alleyX, 0, (frontZ+backZ)/2, Math.PI/2);
  const coveredLength = backZ - frontZ;
  const frontCenter = (alleyX + stairHead) / 2;
  box(town, '#b7aea0', frontCenter, .038, (frontZ+backZ)/2, stairHead - alleyX + .14, .17, coveredLength, false);
  stoneSlab(town, bandStone, soffit, alleyX - .126, stairHead + .04, frontZ, backZ, groundBottom, 3.025);
  box(town, limestone, frontCenter, 3.68, frontZ + .20, stairHead - alleyX, 1.32, .39, false);
  box(side, limestone, 0, 3.68, .17, coveredLength, 1.32, .36, false);
  face(town, frontStone, frontCenter, 3.68, frontZ - .014, stairHead - alleyX, 1.30);
  face(side, sideStone, 0, 3.68, -.021, coveredLength, 1.30);
  box(town, '#e6e1d6', frontCenter, 4.345, frontZ - .029, stairHead - alleyX + .062, .092, .192, false);
  box(side, '#e6e1d6', 0, 4.35, -.041, coveredLength + .07, .083, .153, false);
  stoneSlab(town, bandStone, soffit, alleyX+.035, stairHead, frontZ+.13, backZ, 4.16, 4.33);

  for (const [x1,z1,bottom,top] of [
    [upperEdge,16.55,firstUpperBottom,6.59],
    [upperEdge+.23,16.74,8.13,8.79],
    [upperEdge+.58,17.11,10.35,11.00]
  ]) stoneSlab(town, bandStone, soffit, x1, canopyEnd, z1, backZ+.58, bottom, top);
  box(town, shadow, 11.81, 8.48, 28.66, 14.14, 4.27, 22.51, false);
  const upperGlassSide = groupAt(town, 3.84, 0, 28.35, Math.PI/2);
  ribbon(town, glass, 3.78, 16.97, 6.60, 8.07, 17.36, 12);
  ribbon(upperGlassSide, glass, -10.94, 10.91, 6.59, 8.10, -.014, 17);
  ribbon(town, glass, 3.99, 17.14, 8.80, 10.29, 17.34, 12);
  ribbon(upperGlassSide, glass, 3.81, 10.61, 8.81, 10.30, -.025, 6);
  ribbon(upperGlassSide, glass, -10.81, 3.81, 9.18, 10.29, .72, 11);
  box(upperGlassSide, '#4a453e', -3.58, 8.98, .265, 14.77, .36, .17, false);
  for (const z of [23.94,30.03,36.04]) rod(town, trim, [4.00,8.81,z],[4.00,10.37,z],.102,8,false);
  stoneSlab(town, sideStone, soffit, 3.65, canopyEnd-.13, 17.15, backZ+.33, 10.97, 12.96);
  box(town, '#e5e2d7', 18.65, 10.47, 19.13, 1.89, 5.28, 5.89, false);
  box(town, limestone, 18.61, 13.11, 19.15, 1.98, .12, 6.05, false);

  const ventSide=groupAt(town, canopyEnd-.124, 0, 22.91,-Math.PI/2);
  box(ventSide, '#dedacf', -.05, 7.82, .02, 10.12, 2.44, .24, false);
  for (let r=0;r<4;r++) for(let n=0;n<16;n++){
    const x = -4.68 + n*.61 + (r%2)*.10;
    const slot = box(ventSide, '#5c5346', x, 7.03 + r*.45, -.125, .23, .26, .029, false);
    slot.rotation.z = .09;
  }

  for (const [x,z] of [[4.65,17.91],[11.83,17.91],[18.55,18.72]]) {
    const height = x > 18 ? firstUpperBottom : 2.908;
    rod(town, support, [x,.12,z],[x,height,z],.329,12,false);
    cylinder(town, '#b0a28a',x,.172,z,.344,.108,12,.344,false);
  }
  rod(town, support, [4.56,.16,17.94],[6.80,2.963,18.10],.343,12,false);
  for (const [x,z] of [[4.69,18.02],[10.91,18.08],[4.54,23.73],[4.54,30.15],[4.54,36.44]]){
    rod(town, support, [x,4.32,z],[x,firstUpperBottom+.09,z],.241,10,false);
  }
  rod(town,support,[7.66,4.32,18.03],[8.58,firstUpperBottom,18.48],.246,10,false);
  rail(town, glassRail, alleyX, stairHead, 4.401, 4.401, frontZ - .056, 8);
  rail(side, glassRail, -coveredLength/2, coveredLength/2, 4.401,4.401,-.068,16);
  garageSigns(town, lamps, 7.82, 3.69, frontZ - .041);
  face(town, bannerPanel(), 7.18, 4.91, frontZ - .138, 5.49, .744);
  streetStair(town, glassRail, stairStone, recessedGlass);

  const lobbyLights = parkingLobby(town, lamps, recessedGlass, walk, groundBottom);

  const lower = lamps.circuit('parking-entrance', 'entry');
  const upper = lamps.circuit('parking-balcony', 'parking');
  for (const [x,z] of [[5.49,18.96],[7.56,18.96],[9.88,18.96],[11.65,18.96],[4.12,21.71],[4.12,25.41],[4.12,29.39],[4.12,33.60],[4.12,37.11]]) {
    lower.ceiling(town, x, groundBottom-.022, z, .139, .8);
  }
  for (const [x,z] of [[4.66,18.75],[7.74,18.75],[10.85,18.75],[14.02,18.75],[17.33,18.75],[4.24,22.47],[4.24,27.42],[4.24,32.27],[4.24,37.19]]) {
    upper.ceiling(town, x, firstUpperBottom-.022, z, 4.426, .72);
  }

  for (const [x,z] of [[6.63,19.05],[10.66,19.08]]) entranceBench(town, x, z, x < 8 ? -Math.PI/2 : Math.PI/2);
  raisedBed(town, plants, 4.69, 18.25, 2.38, .92, 12, brick);
  raisedBed(town, plants, 11.86, 18.37, 2.25, .84, 9, brick);
  raisedBed(town, plants, 3.82, 24.82, .66, 8.97, 21, brick);
  raisedBed(town, plants, 3.82, 32.35, .66, 4.63, 13, brick);
  for (let row=0;row<13;row++) {
    box(town,'#cda15b', 8.88, .138, 16.82 + row*.238,.284,.018,.20,false);
    for (let n=0;n<3;n++) box(town,'#e3b56d',8.79+n*.092,.149,16.82+row*.238,.035,.01,.152,false);
  }
  for (const x of [8.26,8.50,8.74,8.98,9.22,9.46]) box(town,'#dfb066',x,.140,16.82,.223,.020,.20,false);
  surface(town, walk, 17.27, .122, 17.73, 8.89, 2.52);
  return lobbyLights;
}

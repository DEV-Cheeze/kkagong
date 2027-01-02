import * as THREE from './vendor/three.module.min.js';
import { addMesh, batch, box, canvasTexture, cylinder, groupAt, horizontalPlane, mapped, plane, randomFrom, rod, tagOutlineMeshes } from './scene-mesh.js';
import { cafeWindowFrame, cafeWindowGlass } from './cafe-map.js';
import { buildBed } from './furniture/my-room-bed.js';
import { bookPile, uprightBook } from './furniture/my-room-books.js';
import { buildDesk, buildDeskAccessories } from './furniture/my-room-desk.js';
import { buildTaskChair } from './furniture/my-room-desk-chair.js';
import { buildRubberPlant } from './furniture/my-room-rubber-plant.js';
import { buildBalconyChair } from './furniture/my-room-balcony-chair.js';
import { buildBalconyTable } from './furniture/my-room-balcony-table.js';
import { cactus } from './furniture/my-room-cactus.js';
import { shelfPlank } from './furniture/my-room-wall-shelf.js';
import { buildCeilingLight, buildStandingLamp, sourceLight } from './my-room-lamps.js';
import { radialGlow } from './pixel-glow.js';
import { buildRiverView } from './river-view.js';
import { projectWindowLight } from './window-sunlight.js';
import { isRainWeather } from './atmosphere.js';
import { bakeMyRoomFloorShadow } from './cafe-floor-shadow.js';
import { shadeRoomCeiling, shadeRoomTrim } from './cafe-room-shadows.js';

const halfWidth = 2.87;
const halfDepth = 2.76;
const wallHeight = 4.50;
const ceilingY = wallHeight + .017;
const ceilingThickness = .091;
const interior = {
  x: [-halfWidth - .001, halfWidth + .001],
  z: [-halfDepth - .001, halfDepth + .001],
  ceiling: ceilingY - ceilingThickness / 2,
  baseShade: .14
};
const trimLighting = { interior, sides: ['front', 'left', 'right', 'bottom', 'top'], resolution: 48 };
const navy = '#30495c';
const paleTrim = '#dbd4c4';
const bronze = '#a58c55';
const wallColor = '#535b6d';
const deskTurn = -Math.PI / 2;
const deskSeat = {
  id: 'my-desk', name: '내 책상', x: .90, z: .88, height: .587, heading: Math.PI / 2,
  tabletop: {
    x: 2.06, y: 1.09, z: 1.13, depth: 1.32,
    surfaceSize: [1.32, 2.846],
    laptopSpot: { x: 1.66, z: .92, yaw: deskTurn, scale: 1.35 },
    laptopDrinkSpot: { x: 1.64, z: .365 }
  }
};
const balconyDoor = { x: 1.18, y: 1.936, width: 2.54, height: 3.78 };
const balconySeat = {
  id: 'my-balcony', name: '베란다 좌석', x: 1.13, z: -4.13, height: .461, heading: Math.PI,
  tabletop: {
    x: .427, y: .615, z: -4.14,
    surfaceSize: [.494, .494],
    drinkSpot: { x: .517, z: -4.13 }, propSpot: { x: .346, z: -4.21 }
  }
};
const roomSeats = [deskSeat, balconySeat];
const balconyEye = { x: balconySeat.x, y: balconySeat.height + .85, z: balconySeat.z };
const entryEye = { x: balconyDoor.x + .34, y: 1.57, z: -1.62 };

function makeFloor(root) {
  box(root, navy, 0, -.157, 0, 2 * halfWidth + .28, .314, 2 * halfDepth + .28);
  box(root, '#546876', 0, -.043, 0, 2 * halfWidth + .282, .045, 2 * halfDepth + .281);
  const boards = canvasTexture(152, 146, ctx => {
    const rand = randomFrom(4419);
    const tones = ['#b18c67', '#bb966e', '#aa825f', '#b79068', '#c19b73'];
    ctx.fillStyle = '#856247';
    ctx.fillRect(0, 0, 152, 146);
    for (let y = 0; y < 146; y += 12) {
      for (let x = -((y / 12 * 27) % 42); x < 152; x += 43) {
        ctx.fillStyle = tones[Math.floor(rand() * tones.length)];
        ctx.fillRect(x + 1, y + 1, 42, 11);
        ctx.fillStyle = '#a67e5d';
        ctx.fillRect(x + 4 + Math.floor(rand() * 12), y + 5, 11 + Math.floor(rand() * 11), 1);
        ctx.fillStyle = '#c39e77';
        ctx.fillRect(x + 7, y + 9, 21, 1);
      }
    }
  });
  horizontalPlane(root, mapped(boards), 0, .003, 0, 2 * halfWidth + .16, 2 * halfDepth + .16);
  const rug = canvasTexture(98, 80, ctx => {
    const rand = randomFrom(4208);
    const thread = ['#a4a19a', '#a9a69e', '#a7a299', '#9d9a92', '#b5b0a5'];
    ctx.fillStyle = '#848178';
    ctx.fillRect(0, 0, 98, 80);
    ctx.fillStyle = '#a5a096';
    ctx.fillRect(1, 1, 96, 78);
    for (let y = 2; y < 78; y += 2) for (let x = 2; x < 96; x += 3) {
      ctx.fillStyle = thread[Math.floor(rand() * thread.length)];
      ctx.fillRect(x + (y % 4 ? 0 : 1), y, 2, 1);
    }
  });
  horizontalPlane(root, mapped(rug), .24, .018, 1.24, 3.23, 2.70);
}

function makeBalcony(parent) {
  const root = groupAt(parent);
  const deck = groupAt(root, 1.21, 0, -3.982);
  const width = 3.58;
  const depth = 2.32;
  box(deck, navy, 0, -.148, 0, width, .286, depth);
  box(deck, '#6f7d7e', 0, -.040, 0, width + .020, .063, depth + .022);
  const tiles = canvasTexture(132, 88, ctx => {
    const random = randomFrom(2183);
    const colors = ['#a79d8f', '#9f9588', '#aca091', '#9b9385', '#a1988e'];
    ctx.fillStyle = '#766f64';
    ctx.fillRect(0, 0, 132, 88);
    for (let row = 0; row < 4; row++) {
      for (let col = -1; col < 6; col++) {
        const x = col * 27 + (row % 2) * 13;
        const y = row * 22;
        ctx.fillStyle = colors[Math.floor(random() * colors.length)];
        ctx.fillRect(x + 1, y + 1, 26, 21);
        ctx.fillStyle = '#b8ad9f';
        ctx.fillRect(x + 1, y + 1, 26, 1);
      }
    }
  });
  horizontalPlane(deck, mapped(tiles), 0, -.004, 0, width - .041, depth - .042);
  const fence = '#38494e';
  const cap = '#907259';
  const ends = [-(width / 2 - .085), width / 2 - .085];
  const front = -depth / 2 + .086;
  const back = depth / 2 - .064;
  box(deck, fence, 0, .191, front, width - .12, .065, .055);
  box(deck, cap, 0, .975, front, width - .108, .079, .112);
  for (let i = 1; i < 15; i++) {
    const x = THREE.MathUtils.lerp(...ends, i / 15);
    box(deck, fence, x, .569, front, .031, .768, .037);
  }
  for (const x of ends) {
    box(deck, fence, x, .191, (back + front) / 2, .053, .065, back - front);
    box(deck, cap, x, .975, (back + front) / 2, .102, .079, back - front + .075);
    for (let i = 1; i < 10; i++) {
      const z = THREE.MathUtils.lerp(front, back, i / 10);
      box(deck, fence, x, .569, z, .037, .768, .031);
    }
    for (const z of [front, back]) {
      box(deck, fence, x, .506, z, .086, 1.012, .086);
      box(deck, '#b49470', x, 1.025, z, .096, .035, .095);
    }
  }

  const chair = groupAt(root, balconySeat.x, 0, balconySeat.z, balconySeat.heading);
  buildBalconyChair(chair);
  tagOutlineMeshes(chair, balconySeat.id);
  const top = balconySeat.tabletop;
  const table = groupAt(root, top.x, 0, top.z);
  buildBalconyTable(table, top.y, fence);
  cactus(root, -.22, -.006, -4.81, .84);
  batch(root, roomSeats);
  for (const object of root.children) object.material = object.material.clone();
  return root;
}

function wall(root, x, z, yaw, width, opening) {
  const group = groupAt(root, x, 0, z, yaw);
  const part = groupAt(group);
  const span = width / 2 + .096;
  const plaster = [];
  const lateral = Math.abs(Math.sin(yaw)) > .5;
  const panel = (x, y, width, height) => {
    const mesh = box(part, wallColor, x, y, 0, width, height, .18);
    plaster.push({ mesh, sides: trimLighting.sides, wall: { lateral, top: interior.ceiling } });
  };
  if (opening) {
    const left = opening.x - opening.width / 2;
    const right = opening.x + opening.width / 2;
    const bottom = opening.y - opening.height / 2;
    const top = opening.y + opening.height / 2;
    panel((-span + left) / 2, wallHeight / 2, span + left, wallHeight);
    panel((span + right) / 2, wallHeight / 2, span - right, wallHeight);
    panel(opening.x, bottom / 2, opening.width, bottom);
    panel(opening.x, (top + wallHeight) / 2, opening.width, wallHeight - top);
  } else {
    panel(0, wallHeight / 2, span * 2, wallHeight);
  }
  box(part, paleTrim, 0, wallHeight - .037, .007, span * 2 + .014, .080, .205);
  box(part, navy, -span + .023, wallHeight / 2 - .02, -.003, .051, wallHeight - .08, .190);
  box(part, navy, span - .023, wallHeight / 2 - .02, -.003, .051, wallHeight - .08, .190);
  const trimRuns = opening ? [[-width / 2, opening.x - opening.width / 2],
    [opening.x + opening.width / 2, width / 2]] : [[-width / 2, width / 2]];
  for (const [start, end] of trimRuns) {
    box(part, '#80644e', (start + end) / 2, .092, .107, end - start, .176, .053);
    box(part, '#ad8c6d', (start + end) / 2, .181, .112, end - start, .024, .052);
  }
  return { group, part, plaster };
}

function makeBalconyEntry({ group, part: back }, exteriorParent, skySeed, cloudField, balcony) {
  const { x, y, width, height } = balconyDoor;
  const bottom = y - height / 2;
  const top = y + height / 2;
  const transom = top - .28;
  const stile = .065;
  const header = .072;
  const frame = groupAt(group);
  const { outer, frame: trim, face } = cafeWindowFrame;
  for (const side of [-1, 1]) {
    const jamb = x + side * (width / 2 + .019);
    box(frame, outer, jamb, y, .071, .132, height + .135, .214);
    box(frame, face, jamb, y, .173, .080, height + .154, .054);
  }
  box(frame, trim, x, top + .039, .108, width + .170, .124, .186);
  box(frame, outer, x, transom, .054, width, header, .125);
  box(frame, face, x, transom + .012, .116, width, .032, .033);
  box(frame, outer, x, (bottom + transom) / 2, .054, stile, transom - bottom, .102);
  box(frame, trim, x, (bottom + transom) / 2, .111, .035, transom - bottom, .033);
  box(frame, trim, x, bottom - .009, .043, width + .154, .063, .280);
  for (const z of [.030, .116]) box(frame, face, x, bottom + .019, z, width + .055, .015, .026);
  box(frame, outer, x - width / 4, bottom + .106, .041, width / 2, .102, .080);
  box(frame, trim, x - width / 4, bottom + .112, .104, width / 2, .045, .029);
  const leafWidth = width / 2;
  const leafHeight = transom - bottom - header / 2;
  const leaf = groupAt(group, x - leafWidth / 2, bottom + leafHeight / 2, .106);
  const leafFrame = groupAt(leaf);
  for (const side of [-1, 1]) {
    box(leafFrame, trim, side * (leafWidth / 2 - .029), 0, 0, .060, leafHeight, .057);
    box(leafFrame, face, side * (leafWidth / 2 - .026), 0, .035, .030, leafHeight, .017);
  }
  box(leafFrame, trim, 0, leafHeight / 2 - .041, 0, leafWidth, .082, .061);
  box(leafFrame, outer, 0, -leafHeight / 2 + .063, 0, leafWidth, .111, .068);
  box(leafFrame, outer, leafWidth / 2 - .085, 1.126 - leaf.position.y, .053, .069, .201, .037);
  box(leafFrame, face, leafWidth / 2 - .085, 1.126 - leaf.position.y, .075, .026, .147, .022);
  shadeRoomTrim([leafFrame], [], trimLighting);
  batch(leafFrame);
  const glass = cafeWindowGlass();
  const fixedGlass = plane(group, glass, x - width / 4, (bottom + transom) / 2, -.026, width / 2 - .03, transom - bottom);
  const upperGlass = plane(group, glass, x, (top + transom) / 2, -.029, width - .028, top - transom);
  const leafGlass = plane(leaf, glass, 0, 0, -.032, leafWidth - .075, leafHeight - .095);

  const woven = canvasTexture(66, 224, ctx => {
    ctx.fillStyle = '#dbc194';
    ctx.fillRect(0, 0, 66, 224);
    for (let row = 0; row < 224; row += 20) {
      ctx.fillStyle = row % 40 ? '#dec69b' : '#e3cca2';
      ctx.fillRect(0, row, 66, 18);
      ctx.fillStyle = '#e9d2a7';
      ctx.fillRect(0, row + 2, 66, 1);
      ctx.fillStyle = '#c1a77f';
      ctx.fillRect(0, row + 19, 66, 1);
    }
    ctx.fillStyle = '#c7ab81';
    ctx.fillRect(0, 0, 2, 224);
    ctx.fillRect(64, 0, 2, 224);
  });
  const blindZ = .195;
  const shade = mapped(woven, '#fff', { side: THREE.DoubleSide });
  const cloth = plane(group, shade, x, top, blindZ, width + .032, 1, true);
  cloth.receiveShadow = false;
  const rail = box(group, '#c5af87', x, top, blindZ + .021, width + .050, .071, .066);
  const grip = box(group, '#a28c68', x, top, blindZ + .061, .195, .052, .054, false);
  box(back, '#e4cea4', x, top - .004, blindZ, width - .035, .085, .117);
  const pullX = x + width / 2 + .172;
  const pullBottom = 1.45;
  rod(back, '#bba582', [pullX, top, .265], [pullX, pullBottom, .265], .012);
  cylinder(back, bronze, pullX, pullBottom, .265, .031, .090, 8);

  const maxDrop = height + .02;
  const minDrop = .115;
  const clothUV = cloth.geometry.attributes.uv;
  let openness = .76;
  const setOpenness = value => {
    const bounded = THREE.MathUtils.clamp(value, 0, 1);
    openness = bounded < .025 ? 0 : bounded > .975 ? 1 : bounded;
    const drop = THREE.MathUtils.lerp(maxDrop, minDrop, openness);
    // Reveal more of the same weave as the blind unrolls.
    const textureEdge = 1 - drop / maxDrop;
    clothUV.setY(2, textureEdge);
    clothUV.setY(3, textureEdge);
    clothUV.needsUpdate = true;
    cloth.scale.y = drop;
    cloth.position.y = top - drop / 2;
    rail.position.y = top - drop;
    grip.position.y = rail.position.y - .015;
    return openness;
  };
  setOpenness(openness);
  const blindWorldZ = group.position.z + blindZ + .090;
  const point = new THREE.Vector3();
  let closure = 0;
  let closed = false;
  let slideStart = null;
  let slideFrom = 0;
  const slideTo = value => {
    closure = value;
    leaf.position.x = x - leafWidth / 2 + leafWidth * value;
  };
  const project = ray => {
    if (!group.visible || ray.direction.z >= -.06) return null;
    const distance = (blindWorldZ - ray.origin.z) / ray.direction.z;
    return distance > 0 ? ray.at(distance, point) : null;
  };
  const blind = {
    get openness() { return openness; },
    travel: maxDrop - minDrop,
    setOpenness,
    project,
    hit(ray, propDistance = Infinity) {
      const p = project(ray);
      if (!p || ray.origin.distanceTo(p) > propDistance) return null;
      const onShade = p.y <= top + .11 && p.y >= rail.position.y - .125 && Math.abs(p.x - x) <= width / 2 + .055;
      const onCord = p.y <= top + .10 && p.y >= pullBottom - .12 && Math.abs(p.x - pullX) <= .11;
      return onShade || onCord ? p.y : null;
    }
  };
  function entranceHit(ray) {
    if (closed || closure > .15) return false;
    const p = project(ray);
    return p && p.x > x + .050 && p.x < x + width / 2 - .028 &&
      p.y > bottom && p.y < Math.min(transom - header / 2, rail.position.y - .082);
  }
  function seatVisible(ray, seatDistance, first) {
    if (!group.visible) return true;
    const distance = (group.position.z - ray.origin.z) / ray.direction.z;
    if (!(distance > 0 && distance < seatDistance)) return true;
    const p = ray.at(distance, point);
    if (p.y >= wallHeight || Math.abs(p.x) >= halfWidth + .186) return true;
    if (closed || closure > .15) return false;
    const left = first ? x - width / 2 + .065 : x + .050;
    return p.x >= left && p.x <= x + width / 2 - .040 &&
      p.y > bottom && p.y < Math.min(transom - header / 2, rail.position.y - .055);
  }

  const glassZ = group.position.z + .041;
  const window = {
    facing: -1, z: glassZ,
    min: [-halfWidth, .001, -halfDepth + .105], max: [halfWidth, wallHeight, halfDepth],
    panes: [
      { left: x - width / 2 + .037, right: x - .121, bottom: bottom + .162, top: transom - header / 2 },
      { left: x + stile / 2, right: x + width / 2 - .037, bottom: bottom + .023, top: transom - header / 2 },
      { left: x - width / 2 + .037, right: x + width / 2 - .037, bottom: transom + header / 2, top: top - .018 }
    ].map(pane => ({ ...pane, z: glassZ }))
  };
  function windowLight(look) {
    if (blind.openness === 0) return null;
    return projectWindowLight(look, window, {
      z: group.position.z + blindZ + .021, bottom: rail.position.y - .035
    });
  }

  const frustum = new THREE.Frustum();
  const viewProjection = new THREE.Matrix4();
  const opening = new THREE.Box3(
    new THREE.Vector3(x - width / 2, bottom, group.position.z - .10),
    new THREE.Vector3(x + width / 2, top, group.position.z + .18)
  );
  const dayGlass = new THREE.Color('#fff');
  const nightGlass = new THREE.Color('#6a7d9c');
  let outside;
  let river;
  let riverBuild;
  let active = false;
  function advanceRiverBuild() {
    if (!riverBuild) {
      const vista = { width, y: balconyEye.y + .15, glassZ: balconyEye.z - width / 1.59 };
      riverBuild = buildRiverView(exteriorParent, balconyEye, vista, skySeed, cloudField, balcony);
    }
    const next = riverBuild.next();
    if (!next.done) return;
    river = next.value;
    riverBuild = undefined;
    if (outside) river.setLook(outside);
  }
  async function preloadRiver(signal) {
    // A direct visit can finish the same build synchronously if preloading is interrupted.
    while (!river && !signal.aborted) {
      const deadline = performance.now() + 8;
      do {
        advanceRiverBuild();
      } while (!river && performance.now() < deadline);
      if (!river) await (globalThis.scheduler?.yield?.() ?? new Promise(resolve => setTimeout(resolve, 0)));
    }
    return river;
  }
  function setConditions(look, animateDoor) {
    outside = look;
    glass.color.copy(nightGlass).lerp(dayGlass, look.interiorDaylight);
    const wet = isRainWeather(look.weather);
    if (wet !== closed) {
      closed = wet;
      slideFrom = closure;
      slideStart = animateDoor ? performance.now() : null;
    }
    if (!animateDoor) {
      slideStart = null;
      slideTo(Number(closed));
    }
    river?.setLook(look);
  }
  function updateView(camera, seatedOutside) {
    const first = camera !== null;
    fixedGlass.visible = upperGlass.visible = leafGlass.visible = !first;
    const open = first && (seatedOutside || blind.openness > 0);
    if (open) frustum.setFromProjectionMatrix(viewProjection.multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse));
    const show = open && (seatedOutside || frustum.intersectsBox(opening));
    active = open && (show || outside?.weather === 'storm');
    if (active) {
      while (!river) advanceRiverBuild();
    }
    river?.setVisible(show);
    return show;
  }
  function animate(now, step, skySeconds, transmission) {
    const doorMoved = slideStart !== null;
    if (doorMoved) {
      const progress = THREE.MathUtils.clamp((now - slideStart) / 480, 0, 1);
      slideTo(THREE.MathUtils.lerp(slideFrom, Number(closed), progress * progress * (3 - 2 * progress)));
      if (progress === 1) slideStart = null;
    }
    return { doorMoved, strike: active ? river.animate(now, step, skySeconds, transmission) : null };
  }
  return { frame, blind, entranceHit, seatVisible, windowLight, setConditions, preloadRiver, updateView, animate, get active() { return active; } };
}

function frameArt(wallPart, x, y, width, height, texture, hasFrame = true) {
  if (hasFrame) {
    box(wallPart, '#423d42', x, y, .114, width + .085, height + .085, .055);
    box(wallPart, '#c1b1a6', x, y, .149, width + .036, height + .036, .048);
  }
  plane(wallPart, mapped(texture), x, y, hasFrame ? .175 : .095, width - .069, height - .069);
}

function emberPoster() {
  return canvasTexture(50, 71, ctx => {
    const rand = randomFrom(6721);
    ctx.fillStyle = '#372a30';
    ctx.fillRect(0, 0, 50, 71);
    for (let y = 0; y < 71; y++) {
      const ash = 10 + Math.floor(6 * Math.sin(y * .12) + (1 - y / 71) * 16);
      ctx.fillStyle = '#ede0c0';
      ctx.fillRect(0, y, ash, 1);
      ctx.fillStyle = '#bcb0a0';
      ctx.fillRect(ash, y, 7, 1);
      ctx.fillStyle = '#6c4a41';
      ctx.fillRect(ash + 7, y, 6, 1);
    }
    for (let x = 0; x < 50; x++) {
      const peak = Math.min(59, 13 + Math.abs(x - 35) * 1.55 + Math.sin(x * .41) * 6);
      ctx.fillStyle = '#6d3829';
      ctx.fillRect(x, Math.floor(peak), 1, 71 - peak);
      ctx.fillStyle = '#a94326';
      ctx.fillRect(x, Math.floor(peak + 8), 1, 63 - peak);
    }
    for (let i = 0; i < 12; i++) {
      let x = 13 + Math.floor(rand() * 36);
      let y = 69 - Math.floor(rand() * 6);
      const length = 15 + Math.floor(rand() * 44);
      for (let step = 0; step < length && y > 9; step++, y--) {
        x += rand() > .52 ? 1 : -1;
        ctx.fillStyle = step < 13 ? '#ef7c29' : '#ce5a28';
        ctx.fillRect(x - 1, y, 3, 2);
        ctx.fillStyle = step < 13 ? '#ffb247' : '#eb7728';
        ctx.fillRect(x, y, 1, 1);
      }
    }
    ctx.fillStyle = '#ffd275';
    for (const [x, y] of [[9, 61], [18, 46], [31, 17], [40, 37], [30, 58], [14, 52], [34, 47], [43, 27]]) ctx.fillRect(x, y, 2, 1);
  });
}

function nightPrint(tall, green) {
  return canvasTexture(31, tall ? 49 : 26, ctx => {
    const h = tall ? 49 : 26;
    ctx.fillStyle = green ? '#262e32' : '#232a38';
    ctx.fillRect(0, 0, 31, h);
    const accent = green ? '#7aa37b' : tall ? '#579fc0' : '#b8a899';
    ctx.fillStyle = '#505761';
    for (let x = 0; x < 31; x++) {
      const land = h - 6 + Math.round(Math.sin(x * .46) * 2.5);
      ctx.fillRect(x, land, 1, h - land);
    }
    for (let i = 0; i < 11; i++) {
      ctx.fillStyle = i % 3 === 0 ? accent : '#656d77';
      ctx.fillRect((i * 17 + 5) % 29 + 1, (i * 7 + 3) % (h - 9) + 2, 1, 1);
    }
    ctx.fillStyle = accent;
    if (tall) {
      for (let x = 3; x < 28; x++) {
        const arc = 5 + Math.round(((x - 15) / 7) ** 2);
        ctx.fillRect(x, arc, 1, 2);
      }
      ctx.fillRect(13, 12, 5, 30);
      ctx.fillStyle = '#a9dcdb';
      ctx.fillRect(15, 10, 2, 32);
    } else {
      for (let x = 2; x < 29; x++) {
        const trace = h - 8 - Math.floor(Math.sin(x * .18) * 8 + (x % 3) * .55);
        ctx.fillRect(x, trace, 1, 2);
      }
    }
  });
}

function candle(parent, effects, rig, x, z, size, glowTexture) {
  const wax = groupAt(parent, x, .057, z);
  const radius = .35 * size;
  cylinder(wax, '#d8c29e', 0, size / 2, 0, radius, size, 10);
  cylinder(wax, '#f2e1b6', 0, size - .009, 0, radius * .91, .017, 10);
  cylinder(wax, '#534531', 0, size + .008, 0, .008, .031, 5);
  const light = new THREE.MeshBasicMaterial({ color: '#f5a760', toneMapped: false });
  const wickLight = new THREE.MeshBasicMaterial({ color: '#ffe2b6', toneMapped: false });
  const flame = groupAt(effects, x, .057 + size, z);
  const drop = addMesh(flame, new THREE.SphereGeometry(1, 8, 7), light, .008, .049, 0, false);
  drop.scale.set(.023, .044, .022);
  drop.rotation.z = -.18;
  const core = addMesh(flame, new THREE.SphereGeometry(1, 6, 5), wickLight, 0, .032, .012, false);
  core.scale.set(.015, .027, .015);
  const glow = new THREE.MeshBasicMaterial({
    map: glowTexture, transparent: true, depthWrite: false, opacity: .43
  });
  const halo = plane(effects, glow, x, .108 + size, z, .375, .339);
  halo.renderOrder = 7;
  const power = .073 + .132 * size;
  const source = sourceLight(rig, flame, [0, .047, .008], { color: '#e8a061', power, reach: 1.12 });
  return { flame, halo, source, power };
}

function wallDecor({ part: left, group: leftWall }, { part: back, group: backWall }, rig) {
  frameArt(left, 1.31, 2.79, 1.55, 1.89, emberPoster(), false);
  frameArt(back, -2.22, 3.40, .74, .615, nightPrint(false, false));
  frameArt(back, -2.22, 2.68, .74, .615, nightPrint(false, true));
  frameArt(back, -1.22, 3.06, .88, 1.336, nightPrint(true, false));

  const upper = shelfPlank(left, -1.43, 2.61, 1.99, .358);
  const lower = shelfPlank(left, -1.43, 1.80, 1.99, .358);
  const bedside = shelfPlank(back, -1.61, 1.72, 1.97, .36);
  const glow = radialGlow(28, [245, 187, 128], [177, 111, 71], 1.9);
  const upperFlames = groupAt(leftWall, upper.position.x, upper.position.y, upper.position.z);
  const bedsideFlames = groupAt(backWall, bedside.position.x, bedside.position.y, bedside.position.z);
  const upperCandles = [[-.70, .182], [-.43, .269], [-.17, .373]].map(([x, h]) =>
    candle(upper, upperFlames, rig, x, .272, h, glow));
  const bedsideCandles = [[-.65, .245], [-.39, .177]].map(([x, h]) =>
    candle(bedside, bedsideFlames, rig, x, .248, h, glow));
  uprightBook(upper, .237, .224, .440, .126, '#bdab98', .21);
  uprightBook(upper, .473, .211, .604, .143, '#4f868c', .09);
  uprightBook(upper, .670, .202, .647, .126, '#bd8d46', .025);
  uprightBook(lower, -.672, .228, .529, .23, '#bbb09f');
  uprightBook(lower, -.425, .228, .489, .137, '#53778b');
  bookPile(lower, -.010, .058, .272, ['#619096', '#e8d4ac', '#d8a54d'], .43, .30);
  cactus(lower, .59, .057, .284, .63);
  bookPile(bedside, .016, .057, .251, ['#c6a696'], .40, .317);
  uprightBook(bedside, .512, .204, .508, .15, '#6d9b93', -.095);
  return [
    { wall: leftWall, candles: upperCandles, phase: 1.64 },
    { wall: backWall, candles: bedsideCandles, phase: 3.76 }
  ];
}

function animateCandles(candleShelves, now, camera, billboard) {
  const seconds = now / 1000;
  let visible = false;
  for (const { wall, candles, phase } of candleShelves) {
    if (!wall.visible) continue;
    visible = true;
    billboard.copy(wall.quaternion).invert().multiply(camera.quaternion);
    for (const [i, candle] of candles.entries()) {
      const offset = phase + i * 1.73;
      const flicker = .91 + .13 * Math.sin(seconds * 11.4 + offset) + .074 * Math.sin(seconds * 19.2 - offset);
      candle.flame.scale.set(1 + (1 - flicker) * .36, flicker, 1);
      candle.flame.rotation.z = .22 * Math.sin(seconds * 8.9 + offset);
      candle.halo.quaternion.copy(billboard);
      candle.halo.material.opacity = .43 * flicker;
      candle.source.intensity = candle.power * flicker;
    }
  }
  return visible;
}

export function createMyRoom(world, skySeed, cloudField) {
  const root = groupAt(world);
  const exterior = groupAt(root);
  const rig = groupAt(root);
  const back = wall(root, 0, -halfDepth - .091, 0, halfWidth * 2, balconyDoor);
  const left = wall(root, -halfWidth - .091, 0, Math.PI / 2, halfDepth * 2);
  const right = wall(root, halfWidth + .091, 0, -Math.PI / 2, halfDepth * 2);
  const front = wall(root, 0, halfDepth + .091, Math.PI, halfWidth * 2);
  const ceiling = groupAt(root);
  const ceilingPanel = box(ceiling, '#d7d1c4', 0, ceilingY, 0, halfWidth * 2 + .34, ceilingThickness, halfDepth * 2 + .34);
  ceilingPanel.receiveShadow = false;
  const ceilingFixture = buildCeilingLight(groupAt(ceiling, .04, wallHeight - .066, -.14), rig);
  shadeRoomCeiling(ceiling, ceilingPanel, interior);
  const door = groupAt(front.part, 1.24, 0, .099);
  box(door, '#654f40', 0, 1.274, 0, 1.14, 2.548, .126);
  box(door, '#90745b', 0, 1.284, .078, 1.028, 2.433, .055);
  cylinder(door, bronze, .327, 1.089, .121, .047, .060, 8).rotation.x = Math.PI / 2;

  const candleShelves = wallDecor(left, back, rig);
  const staticProps = groupAt(root);
  makeFloor(groupAt(root));
  const balcony = makeBalcony(root);
  buildBed(groupAt(staticProps, -1.55, 0, -.78));
  const floorFixture = buildStandingLamp(groupAt(staticProps, -2.17, 0, 1.56), rig);
  const top = deskSeat.tabletop;
  buildDesk(groupAt(staticProps, top.x, 0, top.z, deskTurn), top);
  const accessories = groupAt(root, top.x, 0, top.z, deskTurn);
  accessories.userData.tabletop = top;
  const deskFixture = buildDeskAccessories(accessories, rig, top);
  const entry = makeBalconyEntry(back, exterior, skySeed, cloudField, balcony);
  const chair = groupAt(staticProps, deskSeat.x, 0, deskSeat.z, deskSeat.heading);
  buildTaskChair(chair);
  tagOutlineMeshes(chair, deskSeat.id);
  buildRubberPlant(groupAt(staticProps, -2.25, 0, 2.22));
  root.roomFloorShadow = bakeMyRoomFloorShadow(staticProps, interior, balconyDoor);
  batch(staticProps, roomSeats);
  for (const wall of [back, left, right, front]) {
    const sources = wall === back ? [wall.part, entry.frame] : [wall.part];
    shadeRoomTrim(sources, wall.plaster, trimLighting);
    batch(wall.part);
  }
  batch(entry.frame);

  const tint = new THREE.Color();
  const warm = new THREE.Color('#ffce86');
  const white = new THREE.Color('#f5f8ff');
  const billboard = new THREE.Quaternion();
  const adjustable = [ceilingFixture, floorFixture, deskFixture];
  return {
    root, seats: roomSeats, balconySeat, entryEye, blind: entry.blind,
    tabletopLights: adjustable.map(({ source }) => source),
    tabletopModels: [accessories],
    balconyView: { x: balconyEye.x + .38, y: balconyEye.y + .20, z: balconyEye.z - .24 },
    entranceHit: entry.entranceHit, seatVisible: entry.seatVisible,
    windowLight: entry.windowLight, setConditions: entry.setConditions, preloadRiver: entry.preloadRiver,
    setLampAppearance(appearance) {
      const { strength, glowStrength, glowScale } = appearance;
      const lampOutput = strength ** .82;
      const lensBrightness = Math.min(1, Math.sqrt(strength) * .98);
      tint.copy(warm).lerp(white, appearance.tone);
      for (const { bulb, source, power } of adjustable) {
        bulb.color.set('#252729').lerp(tint, lensBrightness);
        source.color.copy(tint);
        source.intensity = power * lampOutput;
      }
      const { panel, halo } = ceilingFixture;
      panel.visible = halo.visible = strength > 0;
      halo.material.color.copy(tint).lerp(white, .38);
      halo.material.opacity = .65 * Math.sqrt(glowStrength);
      halo.scale.setScalar(glowScale);
    },
    animate(now, camera, step, skySeconds, transmission) {
      const { doorMoved, strike } = entry.animate(now, step, skySeconds, transmission);
      const candlesMove = animateCandles(candleShelves, now, camera, billboard);
      return { active: candlesMove || entry.active || doorMoved, strike, doorMoved };
    },
    updateView(camera, yaw, seatedOutside) {
      const first = camera !== null;
      const side = Math.sin(yaw);
      const depth = Math.cos(yaw);
      back.group.visible = first || depth > .05;
      front.group.visible = first || depth < -.05;
      left.group.visible = first || side > .05;
      right.group.visible = first || side < -.05;
      ceiling.visible = first;
      return entry.updateView(camera, seatedOutside);
    }
  };
}

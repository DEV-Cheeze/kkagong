import * as THREE from './vendor/three.module.min.js';
import { addMesh, batch, box, cafeWindowFrame, cafeWindowGlass, canvasTexture, cylinder, groupAt, mapped, plane, randomFrom, rod, tagOutlineMeshes } from './cafe-map.js';
import { radialGlow } from './pixel-glow.js';
import { createRiverView } from './river-view.js';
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
const walnut = '#654033';
const woodFace = '#936048';
const bevelLight = '#ac7754';
const bronze = '#a58c55';
const shadeGreen = '#29463e';
const wallColor = '#535b6d';
const deskTurn = -Math.PI / 2;
const deskSeat = {
  id: 'my-desk', name: '내 책상', x: .90, z: .88, height: .587, heading: Math.PI / 2,
  tabletop: {
    x: 2.06, y: 1.09, z: 1.13, depth: 1.32,
    surfaceSize: [1.32, 2.846],
    drinkSpot: { x: 1.70, z: .365 }, propSpot: { x: 1.615, z: 2.05 }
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

function sourceLight(rig, socket, offset, { color, power, reach, aim, angle }) {
  const source = aim
    ? new THREE.SpotLight(color, power, reach, angle, .73)
    : new THREE.PointLight(color, power, reach);
  const origin = new THREE.Vector3(...offset);
  source.position.copy(rig.worldToLocal(socket.localToWorld(origin.clone())));
  if (aim) {
    const target = origin.add(new THREE.Vector3(...aim));
    source.target.position.copy(rig.worldToLocal(socket.localToWorld(target)));
    rig.add(source.target);
  }
  rig.add(source);
  return source;
}

function roundedShape(width, height, radius) {
  const x = width / 2;
  const y = height / 2;
  const shape = new THREE.Shape();
  shape.moveTo(-x + radius, -y);
  shape.lineTo(x - radius, -y);
  shape.quadraticCurveTo(x, -y, x, -y + radius);
  shape.lineTo(x, y - radius);
  shape.quadraticCurveTo(x, y, x - radius, y);
  shape.lineTo(-x + radius, y);
  shape.quadraticCurveTo(-x, y, -x, y - radius);
  shape.lineTo(-x, -y + radius);
  shape.quadraticCurveTo(-x, -y, -x + radius, -y);
  return shape;
}

function roundedBlock(parent, color, x, y, z, width, height, depth, radius) {
  const bevel = Math.min(.027, height * .24, radius * .48);
  const shape = roundedShape(width - 2 * bevel, depth - 2 * bevel, radius - bevel);
  const geometry = new THREE.ExtrudeGeometry(shape, {
    depth: height - 2 * bevel, bevelSize: bevel, bevelThickness: bevel, bevelSegments: 2, curveSegments: 4
  });
  geometry.rotateX(-Math.PI / 2).translate(0, bevel - height / 2, 0);
  return addMesh(parent, geometry, color, x, y, z);
}

function horizontalPlane(parent, material, x, y, z, width, depth) {
  const mesh = plane(parent, material, x, y, z, width, depth);
  mesh.rotation.x = -Math.PI / 2;
  mesh.receiveShadow = !material.transparent;
  return mesh;
}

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
  for (const x of [-.30, .30]) for (const z of [-.247, .248]) {
    rod(chair, '#544e46', [x * 1.10, .017, z * 1.23], [x, .431, z], .031, 6);
  }
  for (const x of [-.30, .30]) {
    rod(chair, '#665547', [x, .353, -.258], [x, .968, -.361], .035, 6);
    box(chair, '#655a4a', x, .396, .008, .071, .067, .656);
  }
  roundedBlock(chair, '#788879', 0, .441, .015, .661, .060, .588, .065);
  for (const [i, y] of [.65, .77, .89].entries()) {
    box(chair, ['#946e4d', '#aa8260', '#b48c67'][i], 0, y, -.277 - (y - .65) * .17, .650, .095, .047);
  }
  tagOutlineMeshes(chair, balconySeat.id);
  const top = balconySeat.tabletop;
  const table = groupAt(root, top.x, 0, top.z);
  for (const x of [-.13, .13]) for (const z of [-.13, .13]) {
    rod(table, fence, [x * 1.19, .014, z * 1.19], [x, top.y - .035, z], .022, 6);
  }
  cylinder(table, '#725746', 0, top.y - .042, 0, .260, .061, 48);
  cylinder(table, '#ad8561', 0, top.y - .013, 0, .247, .026, 48);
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

function makeBalconyEntry({ group, part: back }, laptopBounds, exteriorParent, skySeed, cloudField, balcony) {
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
    hit(ray) {
      const p = project(ray);
      if (!p || (ray.intersectsBox(laptopBounds) && laptopBounds.min.z > p.z)) return null;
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
  let active = false;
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
    if (active && !river) {
      const vista = { width, y: balconyEye.y + .15, glassZ: balconyEye.z - width / 1.59 };
      river = createRiverView(exteriorParent, balconyEye, vista, skySeed, cloudField, balcony);
      if (outside) river.setLook(outside);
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
  return { frame, blind, entranceHit, seatVisible, windowLight, setConditions, updateView, animate, get active() { return active; } };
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

function shelfPlank(parent, x, y, width, depth) {
  const shelf = groupAt(parent, x, y, .102);
  roundedBlock(shelf, walnut, 0, -.046, depth / 2, width, .090, depth, .038);
  roundedBlock(shelf, woodFace, 0, .027, depth / 2, width + .072, .061, depth + .06, .044);
  box(shelf, bevelLight, 0, .040, depth + .035, width - .016, .019, .012, false);
  return shelf;
}

function uprightBook(parent, x, z, h, w, color, lean = 0) {
  const book = groupAt(parent, x, .058, z);
  book.rotation.z = lean;
  box(book, '#e5d6b7', 0, h / 2, 0, w, h - .038, .268);
  for (const side of [-1, 1]) box(book, color, side * (w / 2 + .008), h / 2, -.010, .017, h, .292);
  box(book, color, 0, h / 2, .137, w + .030, h, .031);
  box(book, '#cfb687', 0, h * .73, .154, w * .68, .023, .010, false);
}

function bookPile(parent, x, y, z, colors, width, depth) {
  for (const [i, color] of colors.entries()) {
    const book = groupAt(parent, x + i * .034, y + i * .069, z - i * .027, i % 2 ? .115 : -.091);
    const w = width - i * .035;
    roundedBlock(book, color, 0, .033, 0, w, .066, depth, .031);
    box(book, '#e6d5b8', 0, .033, depth / 2 + .002, w - .061, .035, .007, false);
    box(book, '#c4af92', 0, .033, depth / 2 + .008, w - .075, .006, .005, false);
  }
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

function cactus(parent, x, y, z, scale) {
  const plant = groupAt(parent, x, y, z);
  plant.scale.setScalar(scale);
  cylinder(plant, '#a28657', 0, .105, 0, .136, .210, 9, .094);
  cylinder(plant, '#bfa678', 0, .198, 0, .145, .043, 9, .135);
  cylinder(plant, '#61533a', 0, .220, 0, .124, .010, 9);
  for (const [dx, dz, h, color, lean] of [
    [0, -.018, .282, '#6a8c55', -.05],
    [-.064, .032, .160, '#83a162', .34],
    [.067, .024, .208, '#56774e', -.30]
  ]) {
    const stem = addMesh(plant, new THREE.CapsuleGeometry(.047, h - .094, 4, 7), color, dx, .212 + h / 2, dz);
    stem.rotation.z = lean;
    rod(plant, '#9eae73', [dx + .012, .236, dz + .042], [dx + .012 - lean * h * .55, .199 + h, dz + .038], .008, 5, false);
  }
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

function rubberPlant(root) {
  const plant = groupAt(root, -2.25, 0, 2.22);
  cylinder(plant, '#695850', 0, .182, 0, .314, .363, 12, .235);
  cylinder(plant, '#817263', 0, .334, 0, .324, .072, 12, .301);
  cylinder(plant, '#4e4236', 0, .374, 0, .291, .013, 12);
  const leafGeometry = new THREE.BufferGeometry();
  leafGeometry.setAttribute('position', new THREE.Float32BufferAttribute([
    0, 0, 0, -.194, -.032, .23, 0, .075, .252, .200, -.027, .228,
    -.150, -.086, .413, 0, -.023, .427, .149, -.072, .417, .013, -.15, .56
  ], 3));
  leafGeometry.setIndex([0, 1, 2, 0, 2, 3, 1, 4, 2, 2, 4, 5, 2, 5, 6, 2, 6, 3, 4, 7, 5, 5, 7, 6]);
  leafGeometry.computeVertexNormals();
  const greens = ['#4f815f', '#60966f', '#6b9d66', '#417359'].map(color =>
    new THREE.MeshLambertMaterial({ color, side: THREE.DoubleSide, flatShading: true }));
  for (let i = 0; i < 9; i++) {
    const azimuth = i * 2.399 + .35;
    const y = .56 + (i % 5) * .108;
    const reach = .20 + .075 * (i % 3);
    const x = Math.sin(azimuth) * reach;
    const z = Math.cos(azimuth) * reach;
    rod(plant, '#4d6e4d', [0, .359, 0], [x, y, z], .015, 6);
    const leaf = addMesh(plant, leafGeometry, greens[i % greens.length], x, y, z);
    leaf.rotation.set(-.19 + .129 * (i % 4), azimuth, .063 * (i % 3 - 1), 'YXZ');
    leaf.scale.setScalar(.77 + .095 * (i % 4));
  }
}

function gauss(distance, spread) {
  return Math.exp(-((distance / spread) ** 2));
}

function fabricShell(columns, rows, sample) {
  const positions = [], uvs = [], indices = [];
  const stride = columns + 1;
  const layerSize = stride * (rows + 1);
  for (const underside of [false, true]) {
    const offset = underside ? layerSize : 0;
    for (let row = 0; row <= rows; row++) for (let col = 0; col <= columns; col++) {
      positions.push(...sample(col / columns, row / rows, underside));
      uvs.push(col / columns, 1 - row / rows);
      if (col === columns || row === rows) continue;
      const a = offset + row * stride + col;
      const b = a + 1;
      const c = a + stride;
      const d = c + 1;
      if (underside) indices.push(a, b, c, b, d, c);
      else indices.push(a, c, b, b, c, d);
    }
  }
  const hem = [];
  for (let col = 0; col < columns; col++) hem.push(col);
  for (let row = 0; row < rows; row++) hem.push(row * stride + columns);
  for (let col = columns; col > 0; col--) hem.push(rows * stride + col);
  for (let row = rows; row > 0; row--) hem.push(row * stride);
  for (let i = 0; i < hem.length; i++) {
    const a = hem[i], b = hem[(i + 1) % hem.length];
    indices.push(a, b, a + layerSize, b, b + layerSize, a + layerSize);
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  return geometry;
}

function wrinkles(u, v) {
  const diagonal = u - (.23 + .39 * v + .037 * Math.sin(v * 6));
  const fold = u - (.77 - .25 * v + .027 * Math.sin(v * 8 + 1));
  const seam = v - (.079 + .040 * Math.sin(u * 4.1));
  const gather = v - (.38 + .33 * (1 - u) + .025 * Math.sin(u * 7.4));
  const footFold = v - (.73 + .11 * u - .024 * Math.cos(u * 8));
  const gatheredEdge = gauss(u - .84, .34) * (.057 * gauss(gather, .047) - .037 * gauss(gather - .053, .033));
  const liftedFoot = gauss(u - .59, .31) * (.041 * gauss(footFold, .041) - .024 * gauss(footFold - .046, .029));
  return .059 * gauss(diagonal, .094) - .031 * gauss(diagonal - .088, .043)
    + .048 * gauss(fold, .082) - .038 * gauss(fold + .068, .052)
    + .049 * gauss(seam, .044) - .024 * gauss(seam - .053, .038)
    + gatheredEdge + liftedFoot;
}

function duvet(parent) {
  const mesh = fabricShell(30, 34, (u, v, underside) => {
    const spreadX = (u - .5) * (2.58 + .054 * Math.sin(v * 6)) + .024 * v;
    const spreadZ = -.655 + .042 * Math.sin(u * 5 + .3) + (2.562 + .074 * Math.sin(u * 5.3)) * v;
    const side = Math.max(0, Math.abs(spreadX) - .968);
    const foot = Math.max(0, spreadZ - 1.57);
    const outside = Math.hypot(side, foot);
    const overhang = Math.min(.44, 1.51 * outside ** 2 / (outside + .109));
    const sideDrape = Math.min(1, side / .25);
    const footDrape = Math.min(1, foot / .27);
    const edgeX = Math.sign(spreadX) * (.151 + sideDrape * .034 * Math.sin(v * 21 + 1.9));
    const edgeZ = .213 + footDrape * (.024 * Math.sin(23 * u) + .016 * Math.cos(37 * u));
    let x = Math.sign(spreadX) * Math.min(Math.abs(spreadX), .968) + edgeX * (1 - Math.exp(-side / .102));
    let z = Math.min(spreadZ, 1.57) + edgeZ * (1 - Math.exp(-foot / .105));
    const flowingHem = sideDrape * (.026 * Math.sin(v * 16.4 + .88) + .014 * Math.cos(v * 33))
      + footDrape * .022 * Math.sin(u * 20.5);
    let y = .747 + wrinkles(u, v) * (1 - Math.min(.65, outside * 2)) - overhang + flowingHem;
    if (underside) {
      const thickness = .048 + .012 * gauss(v - .09, .12);
      x -= Math.sign(spreadX) * thickness * .67 * sideDrape;
      z -= thickness * .72 * footDrape;
      y -= thickness * (1 - .80 * Math.max(sideDrape, footDrape));
    }
    return [x, y, z];
  });
  const pixels = 76;
  const cloth = canvasTexture(pixels, pixels, ctx => {
    for (let y = 0; y < pixels; y++) for (let x = 0; x < pixels; x++) {
      const u = x / (pixels - 1), v = y / (pixels - 1);
      const foldShade = Math.round((wrinkles(u - .022, v - .018) - wrinkles(u + .022, v + .018)) * 195);
      const hangingShade = Math.round(11 * Math.max(0, (Math.abs(u - .5) - .357) / .143));
      const hem = x < 2 || x > pixels - 3 || y < 2 || y > pixels - 3 ? -11 : 0;
      const grain = (x * 23 + y * 17) % 13 < 3 ? 3 : 0;
      const shade = foldShade + hem + grain - hangingShade;
      ctx.fillStyle = 'rgb(' + (212 + shade) + ',' + (94 + shade) + ',' + Math.max(0, 35 + shade) + ')';
      ctx.fillRect(x, y, 1, 1);
    }
  });
  addMesh(parent, mesh, mapped(cloth), 0, 0, 0);
}

function pillow(parent, color, x, y, z, width, depth, turn) {
  const geometry = fabricShell(18, 15, (u, v, underside) => {
    const s = 2 * u - 1, t = 2 * v - 1;
    const corner = .049;
    const x = width * s / 2 - corner * s ** 9 * t ** 6;
    const z = depth * t / 2 - corner * t ** 9 * s ** 6;
    const loft = Math.sqrt((1 - s ** 8) * (1 - t ** 8));
    const pinchedLeft = .038 * gauss(s + .70 - .36 * t, .112) * gauss(t - .32, .56);
    const pinchedRight = .030 * gauss(s - .78 + .17 * t, .100) * gauss(t + .39, .46);
    const edging = .006 * Math.sin(t * 5 + s * 3 + turn * 16);
    const h = underside ? -.040 * loft - .009 : loft * (.118 - pinchedLeft - pinchedRight) + .011;
    return [x, h + edging, z];
  });
  const cover = canvasTexture(49, 34, ctx => {
    ctx.fillStyle = '#e2c39c';
    ctx.fillRect(0, 0, 49, 34);
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(1, 1, 47, 32);
    ctx.fillStyle = '#eeddd0';
    for (const [startX, startY, slope] of [[4, 22, -.40], [36, 8, .53]]) {
      for (let i = 0; i < 8; i++) ctx.fillRect(startX + i, startY + Math.round(i * slope), 1, 1 + (i % 2));
    }
  });
  const cushion = addMesh(parent, geometry, mapped(cover, color), x, y, z);
  cushion.rotation.y = turn;
}

function bed(root) {
  const frame = groupAt(root, -1.55, 0, -.78);
  for (const x of [-.889, .889]) for (const z of [-1.443, 1.466]) {
    roundedBlock(frame, '#50362d', x, .149, z, .15, .298, .15, .019);
  }
  roundedBlock(frame, walnut, 0, .332, 0, 2.08, .267, 3.39, .084);
  roundedBlock(frame, woodFace, 0, .450, 0, 2.088, .099, 3.399, .093);
  roundedBlock(frame, '#694333', 0, .607, -1.633, 2.10, 1.06, .139, .061);
  roundedBlock(frame, '#83513c', 0, 1.115, -1.641, 2.16, .058, .154, .034);
  roundedBlock(frame, '#c68154', 0, .584, 0, 1.974, .227, 3.222, .133);
  duvet(frame);
  pillow(frame, '#bf582d', .309, .744, -1.20, 1.16, .691, -.081);
  pillow(frame, '#e7ac4d', -.473, .781, -.876, .804, .530, .141);
}

function lampHead(parent, rig, [x, y, z], { size, tilt, pitch = 0, power, reach, angle }) {
  const head = groupAt(parent, x, y, z);
  head.scale.setScalar(size);
  head.rotation.set(pitch, 0, tilt, 'ZXY');
  const profile = [[.220, -.293], [.217, -.255], [.179, -.166], [.136, -.075], [.071, -.017], [.030, .001]];
  const shade = new THREE.LatheGeometry(profile.map(pair => new THREE.Vector2(...pair)), 14);
  addMesh(head, shade, shadeGreen, 0, 0, 0);
  cylinder(head, '#597165', 0, -.286, 0, .223, .024, 14, .217);
  const bulb = new THREE.MeshBasicMaterial({ color: '#ffdfa0', toneMapped: false });
  cylinder(head, bulb, 0, -.297, 0, .197, .018, 14, .199);
  const source = sourceLight(rig, head, [0, -.318, 0], { color: '#ffc787', power, reach, angle, aim: [0, -1, 0] });
  return { bulb, source, power };
}

function standingLamp(root, rig) {
  const lamp = groupAt(root, -2.17, 0, 1.56);
  cylinder(lamp, '#3c4f44', 0, .035, 0, .303, .071, 16, .288);
  cylinder(lamp, '#6d7a60', 0, .073, 0, .276, .026, 16, .283);
  rod(lamp, '#304941', [0, .073, 0], [0, 1.82, 0], .033, 8);
  rod(lamp, '#79816a', [-.018, .089, .017], [-.018, 1.806, .017], .009, 6, false);
  const joint = [0, 1.546, 0];
  const end = [.528, 2.22, -.908];
  rod(lamp, '#415b48', [-.133, 1.378, .194], end, .026, 8);
  cylinder(lamp, '#60705a', ...joint, .057, .075, 8).rotation.x = Math.PI / 2;
  return lampHead(lamp, rig, end, { size: 1, tilt: .19, pitch: .16, power: 3.55, reach: 3.35, angle: .63 });
}

function laptop(parent, rig) {
  const casework = groupAt(parent, .018, 1.093, .023, -.115);
  roundedBlock(casework, '#919a9d', 0, .017, 0, 1.013, .033, .658, .055);
  roundedBlock(casework, '#cad1ce', 0, .036, 0, 1.016, .021, .658, .051);
  rod(casework, '#636e72', [-.357, .049, -.301], [.357, .049, -.301], .021, 8, false);
  for (const z of [-.197, -.103, -.044]) {
    box(casework, '#495257', -.507, .020, z, .006, .011, .041, false);
  }
  for (const x of [-.379, .379]) {
    box(casework, '#a8b1af', x, .052, -.300, .119, .036, .048, false);
  }
  const keyboard = canvasTexture(115, 71, ctx => {
    ctx.fillStyle = '#ccd1ce';
    ctx.fillRect(0, 0, 115, 71);
    ctx.fillStyle = '#858e90';
    ctx.fillRect(5, 4, 105, 36);
    for (let row = 0; row < 5; row++) for (let col = 0; col < 14; col++) {
      if (row === 4 && col > 3 && col < 10) continue;
      const x = 6 + col * 7.3;
      const y = 5 + row * 7;
      ctx.fillStyle = '#282d31';
      ctx.fillRect(Math.round(x), y, 6, 6);
      ctx.fillStyle = '#adb5b3';
      ctx.fillRect(Math.round(x) + 2, y + 2, 1, 1);
    }
    ctx.fillStyle = '#282d31';
    ctx.fillRect(35, 33, 43, 6);
    ctx.fillStyle = '#a3acab';
    ctx.fillRect(35, 47, 45, 20);
    ctx.fillStyle = '#c3cbca';
    ctx.fillRect(36, 48, 43, 18);
  });
  horizontalPlane(casework, mapped(keyboard), 0, .047, .001, .954, .581);

  const lid = groupAt(casework, 0, .058, -.299);
  lid.rotation.x = -.234;
  roundedBlock(lid, '#aab2b1', 0, .313, 0, 1.012, .042, .638, .041).rotation.x = Math.PI / 2;
  roundedBlock(lid, '#242b30', 0, .314, .024, .984, .017, .612, .032).rotation.x = Math.PI / 2;
  const wallpaper = canvasTexture(111, 66, ctx => {
    ctx.fillStyle = '#071c23';
    ctx.fillRect(0, 0, 111, 66);
    const panels = [
      ['#123e44', [[0, 63], [31, 30], [72, 23], [99, 66]]],
      ['#23575d', [[14, 66], [32, 30], [71, 24], [67, 66]]],
      ['#153139', [[70, 22], [110, 10], [111, 66], [67, 66]]],
      ['#744923', [[10, 62], [30, 31], [43, 27], [25, 52]]],
      ['#b87940', [[17, 50], [30, 30], [105, 2], [83, 18], [39, 34]]],
      ['#e8b776', [[29, 35], [42, 27], [103, 4], [74, 23], [34, 41]]],
      ['#ffe3a9', [[31, 33], [38, 28], [104, 3], [79, 19], [35, 35]]],
      ['#fff5cf', [[34, 31], [42, 28], [78, 18], [51, 29], [35, 34]]]
    ];
    for (const [color, corners] of panels) {
      ctx.fillStyle = color;
      ctx.beginPath();
      ctx.moveTo(...corners[0]);
      for (const point of corners.slice(1)) ctx.lineTo(...point);
      ctx.closePath();
      ctx.fill();
    }
  });
  const screen = new THREE.MeshBasicMaterial({ map: wallpaper, toneMapped: false });
  plane(lid, screen, 0, .317, .034, .928, .538);
  box(lid, '#818d8f', 0, .605, .033, .023, .012, .005, false);
  for (const x of [-.195, .195]) {
    sourceLight(rig, lid, [x, .249, .048], {
      color: '#8ce2fb', power: .37, reach: 1.55, angle: 1.15, aim: [0, -.39, 1]
    });
  }
  lid.updateWorldMatrix(true, true);
  return new THREE.Box3().setFromObject(lid);
}

function desk(root, rig, roomRoot) {
  const top = deskSeat.tabletop;
  const work = groupAt(root, top.x, 0, top.z, deskTurn);
  roundedBlock(work, woodFace, 0, top.y - .056, 0, 2.846, .112, top.depth, .058);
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
  const accessories = groupAt(roomRoot, top.x, 0, top.z, deskTurn);
  accessories.userData.tabletop = top;
  bookPile(accessories, -.997, 1.092, -.37, ['#b19786', '#dbb363', '#7d9b8a'], .62, .378);
  const laptopBounds = laptop(accessories, rig);
  bookPile(accessories, .870, 1.093, -.012, ['#bfb49b'], .365, .274);
  rod(accessories, '#ba784b', [1.126, 1.104, -.098], [1.237, 1.104, .185], .016, 6);
  rod(accessories, '#e4bb65', [1.205, 1.104, -.121], [1.309, 1.104, .153], .013, 6);

  const lamp = groupAt(accessories, 1.101, top.y, -.358);
  cylinder(lamp, '#50806b', 0, .025, 0, .143, .049, 12, .129);
  cylinder(lamp, bronze, 0, .051, 0, .124, .019, 12);
  const joint = [.171, .493, -.045];
  const end = [-.195, .698, -.006];
  rod(lamp, '#384a41', [0, .061, 0], joint, .019, 7);
  rod(lamp, '#4a5b4b', joint, end, .018, 7);
  cylinder(lamp, '#6c785a', ...joint, .034, .042, 8).rotation.x = Math.PI / 2;
  const fixture = lampHead(lamp, rig, end, { size: .66, tilt: -.54, power: .67, reach: 1.63, angle: .64 });
  batch(accessories);
  return { fixture, laptopBounds, accessories };
}

function taskChair(root) {
  const chair = groupAt(root, deskSeat.x, 0, deskSeat.z, deskSeat.heading);
  for (let i = 0; i < 5; i++) {
    const angle = .38 + i * (Math.PI * 2 / 5);
    const x = Math.sin(angle) * .414, z = Math.cos(angle) * .414;
    rod(chair, '#8e9998', [0, .164, 0], [x, .095, z], .034, 7);
    const caster = cylinder(chair, '#4f6065', x, .061, z, .056, .054, 10);
    caster.rotation.set(0, angle, Math.PI / 2, 'YXZ');
  }
  cylinder(chair, '#788688', 0, .287, 0, .064, .337, 10);
  cylinder(chair, '#b2bbad', 0, .405, 0, .043, .187, 10);
  roundedBlock(chair, '#dca63d', 0, .548, 0, .719, .093, .642, .148);
  roundedBlock(chair, '#e6b84e', 0, .582, .024, .693, .055, .570, .151);
  const profile = new THREE.Shape();
  profile.moveTo(-.298, 0);
  profile.quadraticCurveTo(-.365, .224, -.290, .468);
  profile.quadraticCurveTo(-.268, .641, -.185, .773);
  profile.quadraticCurveTo(0, .845, .185, .773);
  profile.quadraticCurveTo(.268, .641, .290, .468);
  profile.quadraticCurveTo(.365, .224, .298, 0);
  profile.quadraticCurveTo(0, -.042, -.298, 0);
  const shell = new THREE.ExtrudeGeometry(profile, {
    depth: .033, bevelSegments: 2, bevelSize: .015, bevelThickness: .012, curveSegments: 6
  });
  const { position } = shell.attributes;
  for (let i = 0; i < position.count; i++) {
    const x = position.getX(i), y = position.getY(i), z = position.getZ(i);
    position.setZ(i, z + .40 * x ** 2 + .108 * Math.sin(y * 3.2));
  }
  shell.computeVertexNormals();
  const back = addMesh(chair, shell, '#d7a541', 0, .568, -.258);
  back.rotation.x = -.29;
  tagOutlineMeshes(chair, deskSeat.id);
}

function ceilingHaloTexture() {
  const size = 72;
  return canvasTexture(size, size, ctx => {
    ctx.fillStyle = '#fff';
    for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
      const dx = Math.max(0, Math.abs((x + .5) / size - .5) - .172);
      const dy = Math.max(0, Math.abs((y + .5) / size - .5) - .172);
      const distance = Math.hypot(dx, dy);
      if (distance >= .326) continue;
      ctx.globalAlpha = (1 - distance / .326) ** 2.45;
      ctx.fillRect(x, y, 1, 1);
    }
  });
}

function ceilingLight(ceiling, rig) {
  const height = wallHeight - .066;
  const fixture = groupAt(ceiling, .04, height, -.14);
  roundedBlock(fixture, '#a8aeae', 0, .018, 0, 1.23, .071, 1.19, .100);
  roundedBlock(fixture, '#dedfd8', 0, -.018, 0, 1.275, .060, 1.235, .118);
  roundedBlock(fixture, '#e7e7dd', 0, -.046, 0, 1.165, .031, 1.126, .102);
  const diffuser = new THREE.MeshBasicMaterial({ color: '#fff6df', toneMapped: false });
  const panel = roundedBlock(fixture, diffuser, 0, -.054, 0, 1.122, .033, 1.083, .094);
  panel.castShadow = false;
  const glow = new THREE.MeshBasicMaterial({
    map: ceilingHaloTexture(), transparent: true, depthWrite: false, toneMapped: false
  });
  const halo = plane(fixture, glow, 0, -.079, 0, 1.98, 1.92);
  halo.rotation.x = Math.PI / 2;
  halo.renderOrder = 16;
  const power = 12.8;
  const source = sourceLight(rig, fixture, [0, -.081, 0], { color: '#ffc787', power, reach: 7.9, angle: 1.08, aim: [0, -1, 0] });
  return { bulb: diffuser, source, power, panel, halo };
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
  const ceilingFixture = ceilingLight(ceiling, rig);
  shadeRoomCeiling(ceiling, ceilingPanel, interior);
  const door = groupAt(front.part, 1.24, 0, .099);
  box(door, '#654f40', 0, 1.274, 0, 1.14, 2.548, .126);
  box(door, '#90745b', 0, 1.284, .078, 1.028, 2.433, .055);
  cylinder(door, bronze, .327, 1.089, .121, .047, .060, 8).rotation.x = Math.PI / 2;

  const candleShelves = wallDecor(left, back, rig);
  const staticProps = groupAt(root);
  makeFloor(groupAt(root));
  const balcony = makeBalcony(root);
  bed(staticProps);
  const floorFixture = standingLamp(staticProps, rig);
  const { fixture: deskFixture, laptopBounds, accessories } = desk(staticProps, rig, root);
  const entry = makeBalconyEntry(back, laptopBounds, exterior, skySeed, cloudField, balcony);
  taskChair(staticProps);
  rubberPlant(staticProps);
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
    windowLight: entry.windowLight, setConditions: entry.setConditions,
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

import * as THREE from '../vendor/three.module.min.js';
import { box, canvasTexture, groupAt, mapped, offsetMeshDepth, plane, rod } from '../scene-mesh.js';
import { buildClassicFinancier } from './bakery/classic-financier.js';
import { buildCroissant } from './bakery/croissant.js';
import { buildDoubleChocolateFinancier } from './bakery/double-chocolate-financier.js';
import { buildEarlGreyFinancier } from './bakery/earl-grey-financier.js';
import { buildLemonMadeleine } from './bakery/lemon-madeleine.js';
import { buildMiniCanele } from './bakery/mini-canele.js';
import { buildVanillaMadeleine } from './bakery/vanilla-madeleine.js';
import { displayCaseGlass as glass } from './cafe-display-glass.js';

const bakeryRows = [
  ['vanilla-madeleine', buildVanillaMadeleine, ['바닐라', '마들렌'], '2.8'],
  ['lemon-madeleine', buildLemonMadeleine, ['레몬', '마들렌'], '3.2'],
  ['classic-financier', buildClassicFinancier, ['클래식', '휘낭시에'], '2.8'],
  ['earl-grey-financier', buildEarlGreyFinancier, ['얼그레이', '휘낭시에'], '3.2'],
  ['double-chocolate-financier', buildDoubleChocolateFinancier, ['더블초코', '휘낭시에'], '3.2'],
  ['mini-canele', buildMiniCanele, ['미니', '까눌레'], '1.0']
];

const wire = '#3d3832';
const railY = .065;

function wireRack(parent, width, depth) {
  const xCount = Math.round(width / .048);
  const zCount = Math.round(depth / .055);
  for (let i = 0; i <= xCount; i++) {
    const x = width * (i / xCount - .5);
    rod(parent, wire, [x, railY, -depth / 2], [x, railY, depth / 2], .0036, 5, false);
  }
  for (let i = 0; i <= zCount; i++) {
    const z = depth * (i / zCount - .5);
    rod(parent, wire, [-width / 2, railY + .0038, z], [width / 2, railY + .0038, z], .0036, 5, false);
  }
  for (const x of [-width / 2 + .021, width / 2 - .021]) {
    for (const z of [-depth / 2 + .021, depth / 2 - .021]) {
      rod(parent, wire, [x, .034, z], [x, railY, z], .006, 6, false);
    }
  }
}

function priceCard(parent, x, z, lines, price) {
  const paper = mapped(canvasTexture(96, 106, ctx => {
    ctx.fillStyle = '#f2e7cd';
    ctx.fillRect(0, 0, 96, 106);
    ctx.fillStyle = '#514434';
    ctx.textAlign = 'center';
    ctx.font = '600 18px sans-serif';
    lines.forEach((line, index) => ctx.fillText(line, 48, 25 + 18 * index));
    ctx.fillRect(28, 56, 40, 1);
    ctx.font = '600 17px sans-serif';
    ctx.fillText(price, 48, 78);
  }), '#ffffff', { side: THREE.DoubleSide });
  box(parent, '#9c6946', x, .054, z + .002, .063, .027, .044);
  box(parent, '#c48c64', x, .063, z + .011, .060, .018, .022);
  plane(parent, paper, x, .111, z, .111, .111).rotation.x = -.24;
}

function glassCase(parent, service, width, depth, height) {
  const halfWidth = width / 2;
  const halfDepth = depth / 2;
  const bottom = .044;
  const top = height - .009;
  const panelHeight = top - bottom;
  const middle = (top + bottom) / 2;
  box(parent, '#53665b', 0, .021, 0, width, .027, depth);
  box(parent, '#dfded0', 0, .036, 0, width - .014, .014, depth - .014);

  for (const side of [-1, 1]) {
    const x = side * (halfWidth - .006);
    const z = side * (halfDepth - .006);
    for (const end of [-1, 1]) {
      box(parent, '#618178', x, middle, end * (halfDepth - .006), .010, panelHeight, .011, false);
    }
    box(parent, '#69938a', x, top, 0, .012, .012, depth, false);
    offsetMeshDepth(box(parent, '#557c74', 0, top, z, width - .017, .012, .011, false), 3);
    const sidePane = plane(parent, glass, x, middle, 0, depth - .014, panelHeight);
    sidePane.rotation.y = side * Math.PI / 2;
    sidePane.renderOrder = 2;
  }
  plane(parent, glass, 0, middle, halfDepth - .006, width - .012, panelHeight).renderOrder = 4;
  const rearZ = -halfDepth + .006;
  const fixedRear = plane(parent, glass, -width / 4, middle, rearZ, halfWidth - .006, panelHeight);
  fixedRear.rotation.y = Math.PI;
  fixedRear.renderOrder = 2;
  const door = groupAt(service);
  door.name = 'bakery-rear-door';
  const slidingRear = plane(door, glass, width / 4, middle, rearZ + .018, halfWidth - .006, panelHeight);
  slidingRear.rotation.y = Math.PI;
  slidingRear.renderOrder = 3;
  box(door, '#84968b', halfWidth - .034, middle, rearZ + .005, .012, .098, .018, false);
  const lid = plane(parent, glass, 0, top, 0, width - .019, depth - .019);
  lid.rotation.x = -Math.PI / 2;
  lid.renderOrder = 2;
  box(parent, '#dbe0d4', 0, top - .025, halfDepth - .019, width - .037, .010, .012, false);
  box(parent, '#a6c0b6', 0, .045, halfDepth - .011, width - .028, .006, .007, false);
  return { door, travel: halfWidth - .024 };
}

export function buildBakeryDisplay(parent, { x, y, z, width, depth, height }) {
  const display = groupAt(parent, x, y, z);
  display.name = 'single-tier-bakery-case';
  const service = groupAt(display);
  service.name = 'bakery-service-parts';
  const { door, travel } = glassCase(display, service, width, depth, height);
  const pastries = [];
  wireRack(groupAt(display, 0, 0, -.039), width - .13, depth - .151);

  const column = (width - .14) / bakeryRows.length;
  for (const [index, [id, build, lines, price]] of bakeryRows.entries()) {
    const at = (index - (bakeryRows.length - 1) / 2) * column;
    for (const [row, depthOffset] of [.070, -.157].entries()) {
      const yaw = index < 2 ? (row ? .13 : -.16) : (row ? -.035 : .035);
      const accessible = row === 1 && index >= bakeryRows.length - 2;
      const pastry = groupAt(accessible ? service : display, at + (row ? .009 : -.006), .073, depthOffset, yaw);
      pastry.name = id;
      if (row) pastry.scale.setScalar(.94);
      build(pastry);
      if (accessible) pastries.push(pastry);
    }
    priceCard(display, at, depth / 2 - .060, lines, price);
  }

  const openRack = groupAt(parent, x + width / 2 + .158, y, z);
  openRack.name = 'croissant-rack';
  box(openRack, '#7c6550', 0, .021, 0, .288, .028, depth - .022);
  wireRack(openRack, .277, depth - .038);
  for (const [index, depthOffset] of [.134, -.041, -.215].entries()) {
    const croissant = groupAt(openRack, 0, .073, depthOffset, .19 + .025 * index);
    croissant.name = 'croissant';
    croissant.scale.setScalar(1 - .035 * index);
    buildCroissant(croissant);
  }
  priceCard(openRack, .034, depth / 2 - .038, ['크루아상'], '3.8');
  return { model: service, door, travel, pastries, rearZ: -depth / 2 };
}

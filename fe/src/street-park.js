import { box, canvasTexture, groupAt, mapped, randomFrom, rod } from './cafe-map.js';
import { floorPaving, paving, polygonOnFloor } from './street-materials.js';
import { bicycle, parkingSite } from './street-parking.js';
import { entranceBench } from './furniture/street-entrance-bench.js';

const front = 18.88;
const parkEntrance = parkingSite.canopyEnd + 1.92;
const hedgeStart = parkEntrance + 3.64;
const hedgeEnd = 39.72;

function lawnTexture() {
  const random = randomFrom(6131);
  return mapped(canvasTexture(144, 125, ctx => {
    ctx.fillStyle = '#9b9965';
    ctx.fillRect(0, 0, 144, 125);
    const grass = ['#999366', '#a69c6f', '#8c905b', '#919762', '#838956', '#a7a273'];
    for (let i = 0; i < 1750; i++) {
      const x = Math.floor(random() * 144);
      const y = Math.floor(random() * 125);
      ctx.fillStyle = grass[Math.floor(random() * grass.length)];
      ctx.fillRect(x, y, 1 + Math.floor(random() * 5), 1 + Math.floor(random() * 3));
    }
  }));
}

function playStructure(town) {
  const deck = groupAt(town, 34.10, .137, 23.48, .24);
  const wood = '#bb9160';
  const ends = '#d6ad72';
  for (const x of [-.72, .72]) {
    for (const z of [-.61, .61]) {
      box(deck, wood, x, 1.29, z, .103, 2.58, .106, false);
      box(deck, '#8b8070', x, .09, z, .135, .18, .14, false);
    }
  }
  box(deck, '#94744e', 0, .94, 0, 1.63, .16, 1.41, false);
  for (const z of [-.64, .64]) {
    box(deck, ends, 0, 1.55, z, 1.45, .075, .095, false);
    box(deck, '#a17850', 0, 1.07, z, 1.42, .068, .070, false);
    for (const x of [-.51, -.26, 0, .26, .51]) box(deck, x === 0 ? '#d2a262' : wood, x, 1.32, z, .074, .46, .068, false);
  }
  for (const side of [-1, 1]) {
    const roof = box(deck, side < 0 ? '#91a193' : '#a9b2a0', side * .44, 2.56, 0, 1.01, .078, 1.68, false);
    roof.rotation.z = -.43 * side;
    const fascia = box(deck, '#c2ba9f', side * .44, 2.53, -.849, 1.01, .08, .046, false);
    fascia.rotation.z = roof.rotation.z;
  }
  box(deck, '#a4a995', 0, 2.78, 0, .105, .076, 1.74, false);
  const slide = box(deck, '#94c3ac', 1.27, .597, .04, 1.96, .067, .64, false);
  slide.rotation.z = -.45;
  for (const z of [-.28, .36]) {
    const lip = box(deck, '#70a48f', 1.27, .669, z, 1.95, .137, .046, false);
    lip.rotation.z = slide.rotation.z;
  }
  box(deck, '#9ac5ad', 2.29, .146, .04, .40, .063, .63, false);
  for (let i = 0; i < 5; i++) {
    box(deck, i % 2 ? '#b68e60' : '#c49f72', -1.99 + i * .24, .126 + i * .159, 0, .30, .097, .67, false);
  }
  for (const z of [-.39, .39]) {
    rod(deck, '#84947e', [-1.97,.66,z], [-.75,1.53,z], .032, 6, false);
    rod(deck, '#84947e', [-1.87,.13,z], [-1.87,.73,z], .027, 6, false);
    rod(deck, '#84947e', [-.87,.69,z], [-.87,1.44,z], .027, 6, false);
  }
}

function bicycleParking(town) {
  const rack = groupAt(town, parkEntrance + 2.52, .126, 21.04, -.13);
  for (const x of [-.98, -.35, .28, .91, 1.54]) {
    const points = [[x,.014,-.28],[x,.41,-.28],[x,.54,-.16],[x,.54,.16],[x,.41,.28],[x,.014,.28]];
    for (let i = 1; i < points.length; i++) rod(rack, '#598371', points[i - 1], points[i], .034, 6, false);
  }
  bicycle(town, parkEntrance + 1.73, 21.37, Math.PI / 2 - .13, '#849c79');
  bicycle(town, parkEntrance + 2.63, 21.25, Math.PI / 2 - .13, '#c6a052');
  bicycle(town, parkEntrance + 3.75, 21.43, Math.PI / 2 - .23, '#546e68');
}

function utilityCabinet(town, x, z, width, height, body, panels) {
  const cabinet = groupAt(town, x, .119, z, -.055);
  box(cabinet, body, 0, height / 2, 0, width, height, .49, false);
  box(cabinet, '#74766a', 0, height + .007, -.005, width + .065, .057, .56, false);
  for (const x of [-width * .25, width * .25]) {
    box(cabinet, panels, x, height * .55, -.247, width * .43, height * .80, .037, false);
    box(cabinet, '#555a4c', x + width * .15, height * .64, -.274, .034, .090, .021, false);
  }
}

export function buildParkingPark(town, lamps, plants) {
  const lawn = [
    [parkEntrance, front],[39.96,front],[40.23,21.05],[40.23,33.86],
    [37.96,36.11],[21.82,36.11],[20.98,32.02],[21.03,21.65]
  ];
  floorPaving(town, lawnTexture(), lawn, .116, 9.6, 8.3);
  const pavers = paving(642, ['#aca99b','#c9c6b8','#d3cfc3','#cbc7bb','#dcd7ca','#bba195'], 7, 9, 8, 8);
  floorPaving(town, pavers, [
    [parkEntrance - .02,18.68],[parkEntrance + 4.06,18.68],[parkEntrance + 3.91,20.45],
    [26.35,22.69],[29.53,23.66],[30.54,25.0],[27.84,25.02],[24.72,23.69],[22.91,21.55],[21.18,21.55]
  ], .123);
  floorPaving(town, pavers, [
    [34.36,28.48],[35.67,28.55],[35.81,31.79],[37.94,33.67],[37.14,34.67],[34.49,32.38]
  ], .123);
  const court = [[27.09,22.12],[35.91,22.12],[37.04,23.26],[37.04,29.09],
    [35.82,30.03],[27.95,30.03],[26.82,28.95],[26.82,23.17]];
  polygonOnFloor(town, '#a8c6ac', court, .129);
  polygonOnFloor(town, '#93b8a4', [[27.42,22.33],[35.79,22.33],[36.82,23.34],[36.82,28.99],
    [35.73,29.81],[28.08,29.81],[27.02,28.84],[27.02,23.26]], .131);
  playStructure(town);

  box(town, '#c6c3b4', (hedgeStart + hedgeEnd) / 2, .077, front - .019,
    hedgeEnd - hedgeStart, .12, .184, false);
  for (let x = hedgeStart + .26, i = 0; x < hedgeEnd; x += .51, i++) {
    plants.shrub(town, x, .115, front + .18 + (i % 2) * .075, .77, .30 + .038 * (i % 3), i + 1);
  }
  for (const [x,z,height,seed] of [
    [23.02,20.56,4.68,29],[27.26,20.65,4.61,8],[30.39,30.77,3.55,32],[34.67,20.5,4.83,47],
    [38.68,21.76,4.69,58],[22.88,25.55,4.06,15],[25.48,28.16,4.82,21],
    [24.47,32.02,5.0,55],[28.62,32.15,3.77,40],[33.23,32.67,5.33,51],
    [37.82,30.95,4.82,41],[38.78,34.06,4.97,101]
  ]) {
    plants.tree(town, x, .116, z, height, seed);
  }
  for (const [x,z,seed] of [[22.31,24.47,8],[27.02,21.46,9],[34.92,22.20,12],[38.73,26.26,17],[30.50,34.77,25]]) {
    plants.shrub(town, x, .116, z, 1.19, .65, seed);
  }
  utilityCabinet(town, parkEntrance + .99, 19.74, 1.48, 1.34, '#555d52', '#60685f');
  utilityCabinet(town, 29.12, 19.98, 1.52, .95, '#b6b3a4', '#c4c1b1');
  bicycleParking(town);
  entranceBench(town, 26.04, 26.23, -.85);
  entranceBench(town, 35.46, 31.14, .20);
  lamps.circuit('street', 'street').pole(town, 25.14, 23.74, .92);
}

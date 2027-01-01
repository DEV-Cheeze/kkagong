import * as THREE from '../vendor/three.module.min.js';
import { addMesh, canvasTexture, groupAt, lathe, mapped, randomFrom, rod } from '../scene-mesh.js';
import { tableSteel } from './cafe-steel.js';

const teas = {
  mint: { title: 'MINT BLEND', detail: 'Mint & verbena', amount: .72,
    colors: ['#404128', '#65623b', '#7b7948', '#4d593a', '#a6985b', '#b3a978'] },
  hibiscus: { title: 'HIBISCUS', detail: 'Hibiscus & rose', amount: .78,
    colors: ['#4e2930', '#713943', '#925061', '#b06b72', '#672e33', '#c28c78'] },
  earlGrey: { title: 'EARL GREY', detail: 'Bergamot black tea', amount: .74,
    colors: ['#3e3027', '#594131', '#75563f', '#947052', '#4d597d', '#838eae'] },
  chamomile: { title: 'CHAMOMILE', detail: 'Dried blossoms', amount: .69,
    colors: ['#746038', '#9e7d3c', '#b29450', '#d6b765', '#e5cd8a', '#675f38'] }
};

const radius = .124;
const leafRadius = .111;
const bodyGlass = new THREE.MeshLambertMaterial({
  color: '#e5f3ed', transparent: true, depthWrite: false, opacity: .76,
  userData: { glassFresnel: { base: .057, edge: .42, power: 3 }, glassReflection: true }
});
const moldedGlass = new THREE.MeshLambertMaterial({
  color: '#e0ede6', transparent: true, depthWrite: false, opacity: .88,
  userData: { glassFresnel: { base: .153, edge: .62, power: 2.8 }, glassReflection: true }
});

const leaf = new THREE.BufferGeometry();
leaf.setAttribute('position', new THREE.Float32BufferAttribute([
  -1, 0, 0, -.52, .07, .47, .39, .14, .55, 1, .04, .04, .45, .05, -.49, -.42, 0, -.42, 0, .27, 0
], 3));
leaf.setIndex([0, 1, 6, 1, 2, 6, 2, 3, 6, 3, 4, 6, 4, 5, 6, 5, 0, 6]);
leaf.computeVertexNormals();

function teaTexture(size, height, colors, seed, top) {
  return canvasTexture(size, height, ctx => {
    const random = randomFrom(seed);
    ctx.fillStyle = colors[0];
    ctx.fillRect(0, 0, size, height);
    for (let i = 0; i < size * height / (top ? 20 : 14); i++) {
      const x = random() * size, y = random() * height;
      const angle = random() * Math.PI;
      const length = 1.4 + random() ** 1.7 * (top ? 11 : 6.5);
      const width = length * (.20 + .41 * random());
      const color = colors[1 + Math.floor(random() ** 1.35 * (colors.length - 1))];
      const tip = .1 + random() * .58;
      for (const shift of x < 12 ? [0, size] : x > size - 12 ? [0, -size] : [0]) {
        ctx.save();
        ctx.translate(x + shift, y);
        ctx.rotate(angle);
        ctx.fillStyle = color;
        ctx.beginPath();
        ctx.moveTo(-length, width * .06);
        ctx.lineTo(-length * .48, -width);
        ctx.lineTo(length * tip, -width * .77);
        ctx.lineTo(length, width * .07);
        ctx.lineTo(length * .21, width);
        ctx.lineTo(-length * .62, width * .65);
        ctx.fill();
        ctx.strokeStyle = colors[0];
        ctx.globalAlpha = .34;
        ctx.beginPath();
        ctx.moveTo(-length * .55, 0);
        ctx.lineTo(length * .56, width * .13);
        ctx.stroke();
        ctx.restore();
      }
    }
  });
}

function teaLabel({ title, detail }) {
  const label = canvasTexture(128, 62, ctx => {
    ctx.fillStyle = '#eee8da';
    ctx.fillRect(0, 0, 128, 62);
    ctx.strokeStyle = '#c4b8a2';
    ctx.strokeRect(4.5, 4.5, 119, 53);
    ctx.fillStyle = '#5a594b';
    ctx.textAlign = 'center';
    ctx.font = 'bold 14px Georgia, serif';
    ctx.fillText(title, 64, 29, 105);
    ctx.fillRect(36, 35, 56, 1);
    ctx.font = '10px Georgia, serif';
    ctx.fillText(detail, 64, 48, 105);
  });
  return mapped(label, '#fff', { flatShading: false });
}

function looseTea(jar, tea, height, seed) {
  const fill = height * tea.amount;
  const side = lathe(jar, mapped(teaTexture(192, 112, tea.colors, seed, false), '#fff', { flatShading: false }),
    [[0, .024], [.100, .024], [.109, .039], [leafRadius, .073], [leafRadius, fill * .65], [leafRadius, fill]], 0, 0, 0, 40);
  const top = lathe(jar, mapped(teaTexture(128, 128, tea.colors, seed + 1, true), '#fff', { flatShading: false }),
    [leafRadius, .091, .062, .030, 0].map(r => [r, fill]), 0, 0, 0, 40, false);
  function surface(x, z) {
    const fraction = Math.hypot(x, z) / leafRadius;
    return fill + .015 * (1 - fraction ** 2) + .004 * fraction * Math.sin(31 * x - 16 * z);
  }
  const { position, uv } = top.geometry.attributes;
  for (let i = 0; i < position.count; i++) {
    const x = position.getX(i), z = position.getZ(i);
    position.setY(i, surface(x, z));
    uv.setXY(i, .5 + x / (2 * leafRadius), .5 + z / (2 * leafRadius));
  }
  top.geometry.computeVertexNormals();
  const sides = side.geometry.attributes.position;
  for (let i = 0; i < sides.count; i++) {
    if (sides.getY(i) > fill - .001) sides.setY(i, surface(sides.getX(i), sides.getZ(i)));
  }
  side.geometry.computeVertexNormals();

  const random = randomFrom(seed + 2);
  for (let i = 0; i < 48; i++) {
    const angle = random() * Math.PI * 2;
    const r = .100 * Math.sqrt(random());
    const x = r * Math.cos(angle), z = r * Math.sin(angle);
    const color = tea.colors[1 + Math.floor(random() * (tea.colors.length - 1))];
    const piece = addMesh(jar, leaf, color, x, surface(x, z) + .001 + .004 * random(), z, false);
    piece.scale.set(.003 + .009 * random(), .009, .004 + .008 * random());
    piece.rotation.set((random() - .5) * .49, random() * Math.PI * 2, (random() - .5) * .40);
  }
  return fill;
}

function closure(jar, height) {
  lathe(jar, moldedGlass, [[.104, height - .024], [.116, height - .020], [.120, height - .012],
    [.118, height - .006], [.105, height - .003]], 0, 0, 0, 48, false).renderOrder = 3;
  lathe(jar, '#b2a48d', [[.106, height - .005], [.115, height - .004], [.115, height + .001],
    [.104, height + .004]], 0, 0, 0, 48, false);
  lathe(jar, moldedGlass, [[.092, height + .002], [.118, height + .002], [.125, height + .009],
    [.126, height + .017], [.123, height + .024], [.115, height + .027], [.105, height + .027],
    [.099, height + .031], [.092, height + .033], [.070, height + .036], [0, height + .038]],
    0, 0, 0, 48, false).renderOrder = 4;

  const steel = tableSteel().rim;
  const clasp = groupAt(jar, 0, height - .051, 0, .93);
  // Bent wire connects the collar to the lip of the lid.
  const wire = new THREE.CatmullRomCurve3([
    [-.030, .012, .110], [-.029, -.026, .128], [-.017, -.041, .141],
    [.017, -.041, .141], [.029, -.026, .128], [.030, .012, .110]
  ].map(p => new THREE.Vector3(...p)));
  addMesh(clasp, new THREE.TubeGeometry(wire, 24, .0033, 8, false), steel, 0, 0, 0, false);
  for (const x of [-.021, .021]) rod(clasp, steel, [x, -.015, .130], [x * .8, .066, .123], .0032, 8, false);
  rod(clasp, steel, [-.018, .066, .123], [.018, .066, .123], .004, 8, false);
  rod(clasp, steel, [-.035, .007, -.114], [.035, .007, -.114], .0055, 10, false);
}

export function buildCafeTeaJar(parent, { blend, height, seed }) {
  const jar = groupAt(parent);
  const tea = teas[blend];
  jar.name = `cafe-tea-jar-${blend}`;
  const shoulder = height - .045;
  const fill = looseTea(jar, tea, height, seed);
  const body = [[.091, .005], [.108, .006], [.118, .013], [.122, .022], [radius, .037],
    [radius, shoulder - .018], [.122, shoulder], [.115, shoulder + .014],
    [.107, height - .015], [.105, height + .001], [.099, height + .001]];
  lathe(jar, bodyGlass, body, 0, 0, 0, 48, false).renderOrder = 3;
  lathe(jar, moldedGlass, [[0, .010], [.097, .010], [.111, .012], [.119, .019], [.122, .029]],
    0, 0, 0, 48, false).renderOrder = 4;
  closure(jar, height);

  const labelRadius = radius + .0015;
  addMesh(jar, new THREE.CylinderGeometry(labelRadius, labelRadius, .073, 18, 1, true, -.70, 1.40),
    teaLabel(tea), 0, fill * .62, 0, false);
  return jar;
}

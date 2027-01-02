import * as THREE from '../vendor/three.module.min.js';
import { shadeCafePlant } from '../cafe-plant-shadows.js';
import { addMesh, box, canvasTexture, cylinder, groupAt, lathe, mapped, plane, rod, roundedBlock } from '../scene-mesh.js';

function broadLeaf(parent, base, tip, width, color, cup) {
  const origin = new THREE.Vector3(...base);
  const axis = new THREE.Vector3(...tip).sub(origin);
  const across = new THREE.Vector3(axis.y, -axis.x, 0).normalize();
  const normal = new THREE.Vector3().crossVectors(across, axis).normalize();
  const outline = [
    [0, 0], [-.23, -.16], [-.43, -.095], [-.50, .11], [-.44, .38], [-.25, .67],
    [0, 1], [.25, .69], [.43, .42], [.50, .14], [.43, -.085], [.23, -.16]
  ];
  const point = (acrossLeaf, alongLeaf, rise = 0) => origin.clone()
    .addScaledVector(axis, alongLeaf)
    .addScaledVector(across, acrossLeaf * width)
    .addScaledVector(normal, rise);
  const vertices = [point(0, .38, cup), ...outline.map(([u, v], index) => point(u, v, index > 6 ? -.017 : 0))];
  const indices = outline.flatMap((_, index) => [0, 1 + index, 1 + (index + 1) % outline.length]);
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(vertices.flatMap(v => v.toArray()), 3));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  addMesh(parent, geometry, new THREE.MeshLambertMaterial({ color, side: THREE.DoubleSide }), 0, 0, 0);
  rod(parent, '#59654b', point(0, .03, .004).toArray(), point(0, .39, cup + .003).toArray(), .004, 5, false);
  rod(parent, '#536449', point(0, .39, cup + .003).toArray(), point(0, .74, .008).toArray(), .003, 5, false);
}

function plant(parent, x, y, z) {
  const pot = groupAt(parent, x, y, z);
  pot.name = 'counter-heart-leaf-plant';
  lathe(pot, '#564333', [
    [0, .006], [.126, .006], [.141, .028], [.178, .222], [.186, .229],
    [.186, .251], [.167, .257], [.160, .232], [.143, .041], [0, .037]
  ], 0, 0, 0, 22);
  cylinder(pot, '#392e22', 0, .232, 0, .161, .015, 22);
  const stem = '#566842';
  for (const [from, to] of [
    [[-.018,.24,0],[.006,.52,.008]], [[.006,.52,.008],[.041,.765,-.023]],
    [[.041,.765,-.023],[-.035,.956,-.061]], [[-.035,.956,-.061],[-.127,1.03,-.048]],
    [[.006,.52,.008],[-.110,.633,.072]], [[.021,.622,-.011],[.223,.701,.056]],
    [[.041,.765,-.023],[.245,.851,-.048]], [[.006,.52,.008],[-.111,.480,-.062]]
  ]) rod(pot, stem, from, to, .010, 7);
  broadLeaf(pot, [-.127,1.03,-.048], [-.32,1.112,-.114], .145, '#425632', .014);
  broadLeaf(pot, [-.040,.944,-.061], [.091,1.041,-.130], .112, '#496143', .013);
  broadLeaf(pot, [-.110,.633,.072], [-.271,.494,.136], .236, '#324937', .035);
  broadLeaf(pot, [.223,.701,.056], [.357,.567,.103], .222, '#485a37', .025);
  broadLeaf(pot, [.245,.851,-.048], [.402,.788,-.117], .205, '#2e4132', .021);
  broadLeaf(pot, [-.111,.480,-.062], [-.204,.409,-.151], .173, '#63754f', .020);
  shadeCafePlant(pot);
}

function sprayBottle(parent, x, y, z) {
  const bottle = groupAt(parent, x, y, z, -.2);
  bottle.name = 'counter-trigger-spray';
  lathe(bottle, '#612d29', [
    [0, .005], [.082, .005], [.092, .019], [.094, .201], [.083, .244],
    [.043, .326], [.032, .355], [.031, .386], [0, .386]
  ], 0, 0, 0, 20);
  cylinder(bottle, '#783f36', 0, .350, 0, .038, .022, 18);
  cylinder(bottle, '#c8c5b7', 0, .388, 0, .044, .046, 18);
  roundedBlock(bottle, '#ebe9df', .003, .443, 0, .120, .066, .069, .013);
  roundedBlock(bottle, '#e1ddd2', .066, .453, .001, .059, .037, .055, .008);
  box(bottle, '#9e9d91', .097, .454, .001, .006, .015, .026, false);
  rod(bottle, '#e6e1d2', [.055, .421, .006], [.039, .382, .006], .013, 8);
  rod(bottle, '#cecabc', [.039, .382, .006], [.049, .353, .006], .010, 8);
}

function countertopCard(parent, x, y, z) {
  const card = groupAt(parent, x, y, z, -.17);
  card.name = 'counter-illustrated-card';
  card.rotation.x = -.25;
  card.rotation.z = -.09;
  const print = canvasTexture(48, 64, ctx => {
    ctx.fillStyle = '#739e92';
    ctx.fillRect(0, 0, 48, 64);
    ctx.strokeStyle = '#aac0a6';
    ctx.strokeRect(3.5, 3.5, 41, 57);
    ctx.fillStyle = '#dfd6a0';
    ctx.beginPath();
    ctx.ellipse(24, 25, 15, 13, -.22, 0, Math.PI * 2);
    ctx.fill();
    for (const [x, y] of [[17, 25], [27, 22]]) {
      ctx.fillStyle = '#775c3d';
      ctx.beginPath();
      ctx.ellipse(x, y, 6, 8, -.36, 0, Math.PI * 2);
      ctx.fill();
      ctx.fillStyle = '#d5aa66';
      ctx.beginPath();
      ctx.ellipse(x - 1, y - 2, 4, 5, -.36, 0, Math.PI * 2);
      ctx.fill();
    }
    ctx.fillStyle = '#d6d1a1';
    ctx.fillRect(11, 48, 26, 2);
    ctx.fillRect(16, 53, 16, 2);
  });
  box(card, '#547e74', 0, .130, 0, .205, .260, .016);
  plane(card, mapped(print), 0, .130, .009, .192, .247);
  rod(card, '#6e6e54', [0, .118, -.010], [0, .014, -.074], .013, 6, false);
}

export function buildCounterCorner(parent, height) {
  const corner = groupAt(parent, 2.88, height + .003, -4.77);
  plant(corner, .675, 0, .065);
  sprayBottle(corner, 1.081, 0, -.025);
  countertopCard(corner, 1.331, .022, .059);
  const cord = new THREE.CatmullRomCurve3([
    [-.040, .030, -.411], [.089, .022, -.404], [.230, .024, -.242],
    [.349, .028, -.196], [.490, .023, -.071]
  ].map(point => new THREE.Vector3(...point)));
  addMesh(corner, new THREE.TubeGeometry(cord, 14, .008, 6, false), '#d1c8ad', 0, 0, 0, false);
}

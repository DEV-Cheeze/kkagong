import * as THREE from '../vendor/three.module.min.js';
import { addMesh, batch, box, canvasTexture, cylinder, groupAt, horizontalPlane, lathe, mapped, roundedBlock } from '../scene-mesh.js';

const width = .228;
const depth = .315;
const header = .027;
const sheetDepth = depth - header;
const sheetY = .018;
const sheetStart = -depth / 2 + header;
const diagonal = Math.hypot(width, sheetDepth);
const diagonalX = width / diagonal;
const diagonalZ = sheetDepth / diagonal;
const paperWidth = 192;
const paperHeight = 270;
const lines = [53, 103, 153, 203];
const leftMargin = 36;
const up = new THREE.Vector3(0, 1, 0);
const restingAxis = new THREE.Vector3(.70, 0, -.71).normalize();
const parkedAxis = new THREE.Vector3(1, 0, -.10).normalize();
const sayings = [
  ['Small steps', 'still carry us', 'far from where', 'we began.'],
  ['Attention turns', 'an ordinary day', 'into a place', 'worth staying.'],
  ['Begin softly.', 'Stay curious.', 'Let the work', 'find its rhythm.']
];
export const legalPadFootprint = { halfWidth: .125, front: .158, back: .174, height: .26 };

function paintPaper(ctx) {
  ctx.fillStyle = '#f5df91';
  ctx.fillRect(0, 0, paperWidth, paperHeight);
  ctx.fillStyle = '#bcad76';
  for (let y = 13; y < paperHeight; y += 10) ctx.fillRect(0, y, paperWidth, 1);
  ctx.fillStyle = '#d39865';
  ctx.fillRect(26, 0, 1, paperHeight);
  ctx.fillStyle = '#c2a66d';
  for (let x = 2; x < paperWidth; x += 5) ctx.fillRect(x, 4, 2, 1);
}

function buildPen(parent) {
  const pen = groupAt(parent);
  pen.name = 'legal-pad-fountain-pen';
  lathe(pen, '#17264c', [[.0045, .024], [.007, .027], [.008, .038], [.0087, .105],
    [.0101, .116], [.0106, .151], [.009, .166], [.005, .173], [0, .174]], 0, 0, 0, 18);
  for (const [y, radius, height] of [[.033, .0078, .002], [.112, .0105, .004], [.150, .0109, .002]]) {
    cylinder(pen, '#dcb86e', 0, y, 0, radius, height, 18);
  }
  roundedBlock(pen, '#e8c679', 0, .137, .010, .0045, .045, .0045, .002);
  const nib = new THREE.Shape();
  nib.moveTo(0, 0);
  nib.quadraticCurveTo(.0032, .008, .0062, .014);
  nib.quadraticCurveTo(.0068, .017, .0043, .026);
  nib.lineTo(-.0043, .026);
  nib.quadraticCurveTo(-.0068, .017, -.0062, .014);
  nib.quadraticCurveTo(-.0032, .008, 0, 0);
  nib.closePath();
  const gold = new THREE.MeshPhongMaterial({ color: '#e7bd64', specular: '#fff0c1', shininess: 88 });
  const nibGeometry = new THREE.ExtrudeGeometry(nib, {
    depth: .0011, bevelSize: .00055, bevelThickness: .00034, bevelSegments: 2, curveSegments: 8
  });
  const vertices = nibGeometry.getAttribute('position');
  for (let i = 0; i < vertices.count; i++) {
    const y = vertices.getY(i);
    const x = vertices.getX(i);
    vertices.setZ(i, vertices.getZ(i) + y * .15 - 43 * x * x);
  }
  nibGeometry.computeVertexNormals();
  addMesh(pen, nibGeometry, gold, 0, 0, 0);
  lathe(pen, '#172035', [[0, .008], [.0024, .011], [.0043, .019], [.0046, .026]], 0, 0, -.0013, 12);
  box(pen, '#78542b', 0, .0069, .0023, .00072, .014, .00045, false).rotation.x = .15;
  addMesh(pen, new THREE.CircleGeometry(.00135, 12), '#78542b', 0, .014, .00345, false);
  addMesh(pen, new THREE.SphereGeometry(.0012, 8, 6), '#f6e0ac', 0, .0003, .0011, false);
  batch(pen);
  return { pen, dispose() {
    for (const mesh of pen.children) mesh.geometry.dispose();
    gold.dispose();
  } };
}

export function createLegalPad(parent, _finish, { preview = false } = {}) {
  const model = groupAt(parent);
  model.name = 'table-legal-pad';
  const base = groupAt(model);
  roundedBlock(base, '#b59956', 0, .003, 0, width, .006, depth, .002);
  roundedBlock(base, '#e2c674', 0, .010, 0, width, .012, depth, .002);
  roundedBlock(base, '#151e36', 0, .013, -depth / 2 + header / 2, width + .002, .023, header, .003);
  box(base, '#34405a', 0, .0247, sheetStart - .002, width - .008, .0007, .0014);
  for (const y of [.007, .010, .013]) box(base, '#c2a65d', 0, y, depth / 2 + .0002, width - .004, .0007, .0008, false);
  batch(base);

  const blank = canvasTexture(paperWidth, paperHeight, paintPaper);
  const paper = canvasTexture(paperWidth, paperHeight, paintPaper);
  for (const texture of [blank, paper]) {
    texture.minFilter = texture.magFilter = THREE.LinearFilter;
    texture.userData.linearPixels = true;
  }
  const blankMaterial = mapped(blank);
  const inkMaterial = mapped(paper, '#ffffff', { side: THREE.DoubleSide, flatShading: false });
  const blankPage = horizontalPlane(model, blankMaterial, 0, sheetY - .0011, sheetStart + sheetDepth / 2, width - .002, sheetDepth);
  blankPage.name = 'legal-pad-blank-page';
  const geometry = new THREE.PlaneGeometry(width, sheetDepth, 12, 14);
  const page = addMesh(model, geometry, inkMaterial, 0, 0, 0);
  page.name = 'legal-pad-tear-sheet';
  page.frustumCulled = false;
  const { position, uv } = geometry.attributes;
  const { pen, dispose: disposePen } = buildPen(model);
  const ctx = paper.image.getContext('2d');
  const nib = new THREE.Vector3();
  const axis = new THREE.Vector3();
  const penRight = new THREE.Vector3();
  const penNormal = new THREE.Vector3();
  const penBasis = new THREE.Matrix4();
  const turnTime = 2200;
  const fadeTime = 220;
  const writingTime = preview ? 6800 : 12600;
  const linePause = preview ? 140 : 245;
  const settleTime = 610;
  let saying = 0;
  let written = 0;
  let progress = 0;
  let focused = false;
  let stageStart;
  let transition;
  let inkKey = -1;
  let lastTurn = -1;
  let lastFade = -1;

  function poseSheet(turn, fade = 0) {
    if (turn === lastTurn && fade === lastFade) return;
    lastTurn = turn;
    lastFade = fade;
    const curl = THREE.MathUtils.smoothstep(turn, 0, .88);
    const crease = diagonal * (1 - curl);
    const curvature = Math.PI / diagonal;
    const tear = THREE.MathUtils.smoothstep(turn, .54, .88);
    const followThrough = THREE.MathUtils.smoothstep(turn, .49, 1);
    for (let i = 0; i < position.count; i++) {
      const u = uv.getX(i);
      const v = 1 - uv.getY(i);
      // Curl along the diagonal of the sheet. The lower-right corner leads the pull across the pad.
      const along = u * width * diagonalX + v * sheetDepth * diagonalZ;
      const liftedLength = Math.max(0, along - crease);
      const bend = liftedLength * curvature;
      const tearAt = .07 + .72 * (1 - u);
      const detached = THREE.MathUtils.smoothstep(tear, tearAt, tearAt + .20);
      // The free corner leads the pull past the binding. The attached edge moves as it tears away.
      const follow = followThrough * (.28 * along / diagonal + .72 * detached);
      const pull = liftedLength - Math.sin(bend) / curvature + .105 * follow + .018 * fade;
      position.setXYZ(i, (u - .5) * width - diagonalX * pull,
        sheetY + (1 - Math.cos(bend)) / curvature + .055 * follow + .014 * fade,
        sheetStart + v * sheetDepth - diagonalZ * pull);
    }
    position.needsUpdate = true;
    geometry.computeVertexNormals();
    page.visible = fade < 1;
    const opacity = 1 - fade;
    inkMaterial.transparent = opacity < 1;
    inkMaterial.opacity = opacity;
    inkMaterial.depthWrite = opacity === 1;
    page.castShadow = opacity === 1;
  }

  function penAt(amount, write, lift = 0, park = 0) {
    const text = sayings[saying];
    const line = Math.min(text.length - 1, Math.floor(write));
    const fraction = Math.min(1, write - line);
    ctx.font = 'italic 20px "Segoe Script", "Brush Script MT", cursive';
    const lineWidth = Math.min(paperWidth - leftMargin - 12, ctx.measureText(text[line]).width);
    const x = leftMargin + lineWidth * fraction;
    const z = sheetStart + (lines[line] - 1 + Math.sin(fraction * 79) * 1.4) / paperHeight * sheetDepth;
    nib.set((x / paperWidth - .5) * width, sheetY + .002 + lift, z);
    pen.position.set(-.061 - .021 * park, sheetY + .012 - .002 * park, .056 + .060 * park).lerp(nib, amount);
    axis.set(.24 - 3.4 * nib.x, .73, .30 - 3.4 * nib.z).normalize();
    axis.lerp(restingAxis, 1 - amount).normalize();
    axis.lerp(parkedAxis, park * (1 - amount)).normalize();
    penRight.crossVectors(axis, up).normalize();
    penNormal.crossVectors(penRight, axis);
    pen.quaternion.setFromRotationMatrix(penBasis.makeBasis(penRight, axis, penNormal));
  }

  function ink() {
    const key = saying * 1000 + Math.round(written * 165);
    if (key === inkKey) return;
    inkKey = key;
    paintPaper(ctx);
    const text = sayings[saying];
    ctx.fillStyle = '#273458';
    ctx.font = 'italic 20px "Segoe Script", "Brush Script MT", cursive';
    const maxWidth = paperWidth - leftMargin - 12;
    for (const [index, line] of text.entries()) {
      const amount = THREE.MathUtils.clamp(written - index, 0, 1);
      if (!amount) break;
      ctx.save();
      ctx.beginPath();
      ctx.rect(leftMargin - 3, lines[index] - 25, 4 + Math.min(maxWidth, ctx.measureText(line).width) * amount, 32);
      ctx.clip();
      ctx.fillText(line, leftMargin, lines[index], maxWidth);
      ctx.restore();
    }
    paper.needsUpdate = true;
  }

  function resetTear() { poseSheet(0); }

  resetTear();
  penAt(0, 0);
  return {
    model,
    thumbnailOpen: false,
    previewFocusDuration: 14500,
    get previewLift() {
      const rise = THREE.MathUtils.smoothstep(lastTurn, .29, .86);
      return .15 * rise * (1 - THREE.MathUtils.smoothstep(lastFade, .65, 1));
    },
    setOpen(open, now, allowMotion = true) {
      if (open !== focused) {
        focused = open;
        stageStart = undefined;
        resetTear();
      }
      transition = allowMotion && progress !== Number(open) ? { from: progress, at: now } : null;
      if (!transition) {
        progress = Number(open);
        penAt(progress, written);
      }
    },
    animate(now, allowMotion = true) {
      if (transition) {
        const amount = allowMotion ? THREE.MathUtils.smootherstep(now - transition.at, 0, settleTime) : 1;
        progress = THREE.MathUtils.lerp(transition.from, Number(focused), amount);
        penAt(progress, written, Math.sin(Math.PI * amount) * .041);
        model.userData.tabletopPose = Math.round(progress * 8);
        if (amount === 1) transition = null;
        return true;
      }
      if (!focused || !allowMotion) {
        if (lastTurn > 0) resetTear();
        stageStart = undefined;
        penAt(progress, written);
        return false;
      }
      const text = sayings[saying];
      const perLine = writingTime / text.length + linePause;
      stageStart ??= now - written * perLine;
      const elapsed = now - stageStart;
      const writingEnd = text.length * perLine;
      const sinceTear = elapsed - writingEnd - 280;
      const turn = THREE.MathUtils.clamp(sinceTear / turnTime, 0, 1);
      const fade = THREE.MathUtils.smoothstep(sinceTear, turnTime, turnTime + fadeTime);
      if (fade === 1) {
        saying = (saying + 1) % sayings.length;
        written = 0;
        stageStart = now + 160;
        resetTear();
      } else {
        const line = Math.floor(Math.max(0, elapsed) / perLine);
        written = Math.min(text.length, line + Math.min(1, (Math.max(0, elapsed) % perLine) / (perLine - linePause)));
        poseSheet(turn, fade);
      }
      const lineChange = Math.max(0, elapsed) % perLine;
      const lift = !turn && lineChange > perLine - linePause
        ? Math.sin(Math.PI * (lineChange - perLine + linePause) / linePause) * .018 : 0;
      const clearSheet = THREE.MathUtils.smoothstep(sinceTear, -270, 130);
      const writingIn = THREE.MathUtils.smoothstep(elapsed, -160, 0);
      const park = Math.max(clearSheet, 1 - writingIn);
      penAt(1 - park, written, lift + .018 * Math.sin(Math.PI * park), park);
      ink();
      model.userData.tabletopPose = 8 + Math.round(turn * 16 + fade * 3);
      return true;
    },
    dispose() {
      model.removeFromParent();
      for (const mesh of [...base.children, blankPage, page]) mesh.geometry.dispose();
      blankMaterial.dispose();
      inkMaterial.dispose();
      blank.dispose();
      paper.dispose();
      disposePen();
    }
  };
}
